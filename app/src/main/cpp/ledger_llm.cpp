#include "llama.h"

#include <algorithm>
#include <array>
#include <functional>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#include <jni.h>
#else
#include <iostream>
#endif

namespace {
constexpr int context_size = 4096;
constexpr int output_limit = 480;
constexpr int reasoning_limit = 384;
constexpr char grammar[] = R"gbnf(
root ::= ws "[" ws (entry (ws "," ws entry){0,5})? ws "]" ws
entry ::= "[" ws (expense | income) ws "," ws amount ws "," ws date ws "]"
expense ::= "\"EXPENSE\"" ws "," ws ("\"FOOD\"" | "\"TRANSPORT\"" | "\"GROCERIES\"" | "\"SHOPPING\"" | "\"BILLS\"" | "\"HEALTH\"" | "\"EDUCATION\"" | "\"OTHER\"")
income ::= "\"INCOME\"" ws "," ws ("\"SALARY\"" | "\"BUSINESS\"" | "\"GIFT\"" | "\"OTHER\"")
amount ::= "\"" [0-9.+*/() -]{1,96} "\""
date ::= "\"" ("today" | "yesterday" | [+-] [0-9]{1,4} [dwm] | weekday | iso) "\""
weekday ::= ("last-" | "next-") ("mon" | "tue" | "wed" | "thu" | "fri" | "sat" | "sun")
iso ::= [0-9]{4} "-" [0-9]{2} "-" [0-9]{2}
ws ::= [ \t\n\r]{0,8}
)gbnf";
constexpr char metadata_grammar[] = R"gbnf(
root ::= ws "[" ws entry (ws "," ws entry){0,5} ws "]" ws
entry ::= "[" ws title ws "," ws wallet ws "]"
title ::= "\"" [a-zA-Z0-9 .,'&()/+-]{1,80} "\""
wallet ::= "\"" [a-zA-Z0-9 .,'&()/+-]{0,60} "\""
ws ::= [ \t\n\r]{0,8}
)gbnf";

class LedgerModel {
public:
    explicit LedgerModel(const char * path) {
        static const bool initialized = [] {
#ifdef __ANDROID__
            llama_log_set([](ggml_log_level level, const char * message, void *) {
                if (level == GGML_LOG_LEVEL_ERROR) {
                    __android_log_write(ANDROID_LOG_ERROR, "KhataSnapSmart", message);
                }
            }, nullptr);
#else
            llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
#endif
            llama_backend_init();
            return true;
        }();
        (void) initialized;
        auto model_params = llama_model_default_params();
        model_params.n_gpu_layers = 0;
        model.reset(llama_model_load_from_file(path, model_params));
        if (!model) throw std::runtime_error("Could not load LFM3 weights");

        auto params = llama_context_default_params();
        params.n_ctx = context_size;
        params.n_batch = context_size;
        params.n_threads = std::clamp(std::thread::hardware_concurrency(), 1u, 6u);
        params.n_threads_batch = params.n_threads;
        context.reset(llama_init_from_model(model.get(), params));
        if (!context) throw std::runtime_error("Could not create LFM3 context");

#ifdef __ANDROID__
        // Exercise the CPU graph and touch mapped weights during startup.
        const auto * vocab = llama_model_get_vocab(model.get());
        llama_token token = llama_vocab_bos(vocab);
        if (token == LLAMA_TOKEN_NULL) token = llama_vocab_eos(vocab);
        if (token == LLAMA_TOKEN_NULL || llama_decode(context.get(), llama_batch_get_one(&token, 1)) != 0) {
            throw std::runtime_error("Could not warm up LFM3");
        }
        llama_memory_clear(llama_get_memory(context.get()), true);
#endif
    }

    std::string parse(const std::string & prompt, bool metadata = false,
                      const std::function<bool()> & cancelled = {}) {
        if (cancelled && cancelled()) return {};
        const auto * vocab = llama_model_get_vocab(model.get());
        std::vector<llama_token> tokens(context_size);
        int count = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), tokens.size(), false, true);
        if (count <= 0 || count + reasoning_limit + output_limit > context_size) throw std::runtime_error("Entry text is too long");

        llama_memory_clear(llama_get_memory(context.get()), true);
        if (llama_decode(context.get(), llama_batch_get_one(tokens.data(), count)) != 0) {
            throw std::runtime_error("LFM3 could not read the entry");
        }
        bool thinking = prompt.size() >= 7 && prompt.compare(prompt.size() - 7, 7, "<think>") == 0;
        if (thinking) {
            std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> thinker(
                llama_sampler_init_greedy(), llama_sampler_free);
            std::string reasoning;
            std::array<char, 256> thought_piece{};
            bool finished = false;
            for (int i = 0; i < reasoning_limit; ++i) {
                if (cancelled && cancelled()) return {};
                llama_token token = llama_sampler_sample(thinker.get(), context.get(), -1);
                if (llama_vocab_is_eog(vocab, token)) break;
                int length = llama_token_to_piece(vocab, token, thought_piece.data(), thought_piece.size(), 0, true);
                if (length <= 0) throw std::runtime_error("Invalid reasoning token");
                reasoning.append(thought_piece.data(), length);
                if (llama_decode(context.get(), llama_batch_get_one(&token, 1)) != 0) {
                    throw std::runtime_error("Could not reason about the entry");
                }
                if (reasoning.find("</think>") != std::string::npos) { finished = true; break; }
            }
            if (!finished) {
                const std::string end = "\n</think>\n";
                int end_count = llama_tokenize(vocab, end.data(), end.size(), tokens.data(), tokens.size(), false, true);
                if (end_count <= 0 || llama_decode(context.get(), llama_batch_get_one(tokens.data(), end_count)) != 0) {
                    throw std::runtime_error("Could not finish reasoning");
                }
            }
        }
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        std::string constrained_grammar = metadata ? metadata_grammar : grammar;
        if (metadata) {
            const std::string marker = "Expected rows: ";
            size_t start = prompt.find(marker);
            if (start != std::string::npos) {
                int rows = std::stoi(prompt.substr(start + marker.size()));
                if (rows < 1 || rows > 6) throw std::runtime_error("Invalid metadata row count");
                std::string repeat = "{" + std::to_string(rows - 1) + "}";
                constrained_grammar.replace(constrained_grammar.find("{0,5}"), 5, repeat);
            }
        }
        auto * constraint = llama_sampler_init_grammar(vocab, constrained_grammar.c_str(), "root");
        if (!constraint) throw std::runtime_error("Could not load the ledger grammar");
        llama_sampler_chain_add(sampler.get(), constraint);
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());

        std::string result;
        std::array<char, 256> piece{};
        int depth = 0;
        bool quoted = false;
        bool started = false;
        for (int i = 0; i < output_limit; ++i) {
            if (cancelled && cancelled()) return {};
            llama_token token = llama_sampler_sample(sampler.get(), context.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) return result;
            int length = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, false);
            if (length <= 0) throw std::runtime_error("Invalid LFM3 output token");
            result.append(piece.data(), length);
            for (int j = 0; j < length; ++j) {
                char ch = piece[j];
                if (ch == '"') quoted = !quoted;
                if (!quoted && ch == '[') { ++depth; started = true; }
                if (!quoted && ch == ']') --depth;
            }
            // Stop at the complete array rather than generating unlimited trailing whitespace.
            if (started && depth == 0 && !quoted) return result;
            if (llama_decode(context.get(), llama_batch_get_one(&token, 1)) != 0) {
                throw std::runtime_error("LFM3 could not finish the entry");
            }
        }
        throw std::runtime_error("LFM3 output exceeded the ledger limit");
    }

private:
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    std::unique_ptr<llama_context, decltype(&llama_free)> context{nullptr, llama_free};
};
}  // namespace

#ifdef __ANDROID__
extern "C" JNIEXPORT jlong JNICALL Java_np_paisaledger_SmartEngine_open(JNIEnv * env, jclass, jstring path) {
    const char * chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return 0;
    jlong handle = 0;
    try {
        handle = reinterpret_cast<jlong>(new LedgerModel(chars));
    } catch (const std::exception & error) {
        __android_log_write(ANDROID_LOG_ERROR, "KhataSnapSmart", error.what());
    }
    env->ReleaseStringUTFChars(path, chars);
    return handle;
}

extern "C" JNIEXPORT jstring JNICALL Java_np_paisaledger_SmartEngine_generate(
        JNIEnv * env, jclass, jlong handle, jbyteArray input, jboolean metadata, jobject cancelled) {
    try {
        jclass flag_class = env->GetObjectClass(cancelled);
        if (!flag_class) return nullptr;
        jmethodID get = env->GetMethodID(flag_class, "get", "()Z");
        env->DeleteLocalRef(flag_class);
        if (!get) return nullptr;
        std::string prompt(env->GetArrayLength(input), '\0');
        env->GetByteArrayRegion(input, 0, prompt.size(), reinterpret_cast<jbyte *>(prompt.data()));
        if (env->ExceptionCheck()) return nullptr;
        std::string result = reinterpret_cast<LedgerModel *>(handle)->parse(prompt, metadata, [&] {
            bool stop = env->CallBooleanMethod(cancelled, get);
            return env->ExceptionCheck() || stop;
        });
        if (env->ExceptionCheck()) return nullptr;
        return env->NewStringUTF(result.c_str()); // The output grammar is ASCII.
    } catch (const std::exception & error) {
        __android_log_write(ANDROID_LOG_ERROR, "KhataSnapSmart", error.what());
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL Java_np_paisaledger_SmartEngine_close(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<LedgerModel *>(handle);
}
#else
int main(int argc, char ** argv) {
    if (argc != 2) return 2;
    try {
        LedgerModel model(argv[1]);
        size_t length;
        while (std::cin >> length && std::cin.get() == '\n' && length <= 16384) {
            std::string prompt(length, '\0');
            if (!std::cin.read(prompt.data(), length)) return 2;
            try {
                bool metadata = prompt.find("system\nEnrich the verified NPR transactions") != std::string::npos;
                std::string result = model.parse(prompt, metadata);
                std::replace(result.begin(), result.end(), '\n', ' ');
                std::replace(result.begin(), result.end(), '\r', ' ');
                std::cout << result << std::endl;
            } catch (const std::exception &) {
                std::cout << "null" << std::endl;
            }
        }
    } catch (const std::exception & error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
#endif
