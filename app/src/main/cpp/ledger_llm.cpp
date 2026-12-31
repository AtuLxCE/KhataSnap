#include "llama.h"

#include <algorithm>
#include <array>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

#ifdef __ANDROID__
#include <jni.h>
#else
#include <iostream>
#endif

namespace {
constexpr int context_size = 2048;
constexpr int output_limit = 480;
constexpr char grammar[] = R"gbnf(
root ::= "[" (entry ("," entry){0,5})? "]"
entry ::= "[" kind "," category "," amount "," date "]"
kind ::= "\"EXPENSE\"" | "\"INCOME\""
category ::= "\"FOOD\"" | "\"TRANSPORT\"" | "\"GROCERIES\"" | "\"SHOPPING\"" | "\"BILLS\"" | "\"HEALTH\"" | "\"EDUCATION\"" | "\"SALARY\"" | "\"BUSINESS\"" | "\"GIFT\"" | "\"OTHER\""
amount ::= "\"" [0-9.+*/() -]{1,96} "\""
date ::= "\"" ("today" | "yesterday" | [+-] [0-9]{1,4} [dwm] | weekday | iso) "\""
weekday ::= ("last-" | "next-") ("mon" | "tue" | "wed" | "thu" | "fri" | "sat" | "sun")
iso ::= [0-9]{4} "-" [0-9]{2} "-" [0-9]{2}
)gbnf";

class LedgerModel {
public:
    explicit LedgerModel(const char * path) {
        static const bool initialized = [] {
            llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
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
    }

    std::string parse(const std::string & prompt) {
        const auto * vocab = llama_model_get_vocab(model.get());
        std::vector<llama_token> tokens(context_size);
        int count = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), tokens.size(), false, true);
        if (count <= 0 || count + output_limit > context_size) throw std::runtime_error("Entry text is too long");

        llama_memory_clear(llama_get_memory(context.get()), true);
        if (llama_decode(context.get(), llama_batch_get_one(tokens.data(), count)) != 0) {
            throw std::runtime_error("LFM3 could not read the entry");
        }
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        auto * constraint = llama_sampler_init_grammar(vocab, grammar, "root");
        if (!constraint) throw std::runtime_error("Could not load the ledger grammar");
        llama_sampler_chain_add(sampler.get(), constraint);
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());

        std::string result;
        std::array<char, 256> piece{};
        for (int i = 0; i < output_limit; ++i) {
            llama_token token = llama_sampler_sample(sampler.get(), context.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) return result;
            int length = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, false);
            if (length <= 0) throw std::runtime_error("Invalid LFM3 output token");
            result.append(piece.data(), length);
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
    } catch (const std::exception &) {
        // A missing or unusable model leaves manual entry available.
    }
    env->ReleaseStringUTFChars(path, chars);
    return handle;
}

extern "C" JNIEXPORT jstring JNICALL Java_np_paisaledger_SmartEngine_generate(
        JNIEnv * env, jclass, jlong handle, jbyteArray input) {
    try {
        std::string prompt(env->GetArrayLength(input), '\0');
        env->GetByteArrayRegion(input, 0, prompt.size(), reinterpret_cast<jbyte *>(prompt.data()));
        if (env->ExceptionCheck()) return nullptr;
        std::string result = reinterpret_cast<LedgerModel *>(handle)->parse(prompt);
        return env->NewStringUTF(result.c_str()); // The output grammar is ASCII.
    } catch (const std::exception &) {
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
                std::cout << model.parse(prompt) << std::endl;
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
