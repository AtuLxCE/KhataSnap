package np.paisaledger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

import java.io.BufferedReader;
import java.io.BufferedOutputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class SmartParserTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    private record Example(String prompt, List<String> expected) {}

    @Test public void calculatesPaisaAndResolvesDatesWithoutModelArithmetic() throws Exception {
        assertEquals(List.of("EXPENSE BILLS 2026-12-24 98875", "INCOME OTHER 2026-12-30 3350"), signatures(
            "[[\"EXPENSE\",\"BILLS\",\"1000*(1-15/100)+138.75\",\"-1w\"],"
                + "[\"INCOME\",\"OTHER\",\"100.50/3\",\"yesterday\"]]"));
        assertThrows(ArithmeticException.class,
            () -> signatures("[[\"EXPENSE\",\"OTHER\",\"1/0\",\"today\"]]"));
        assertThrows(IllegalArgumentException.class,
            () -> signatures("[[\"EXPENSE\",\"SALARY\",\"200\",\"today\"]]"));
        assertThrows(IllegalArgumentException.class,
            () -> signatures("[[\"EXPENSE\",\"FOOD\",\"200\",\"tomorrow\"]]"));
    }

    @Test public void runsThirtyPromptsWithTheBundledLfm3Checkpoint() throws Exception {
        String runner = System.getenv("KHATASNAP_SMART_TEST_RUNNER");
        String model = System.getenv("KHATASNAP_SMART_TEST_MODEL");
        assumeTrue("Set the native runner and model paths to execute the model evaluation", runner != null && model != null);
        List<Example> examples = List.of(
            example("Lunch cost NPR 275 today.", "EXPENSE FOOD 2026-12-31 27500"),
            example("NPR 90 bus fare yesterday.", "EXPENSE TRANSPORT 2026-12-30 9000"),
            example("My December salary of 62,500 rupees was credited today.", "INCOME SALARY 2026-12-31 6250000"),
            example("Paid NPR 460.75 for vegetables and rice.", "EXPENSE GROCERIES 2026-12-31 46075"),
            example("Bought shoes for NPR 2,300 on 2026-12-15.", "EXPENSE SHOPPING 2026-12-15 230000"),
            example("I paid the doctor 800 rupees three days ago.", "EXPENSE HEALTH 2026-12-28 80000"),
            example("Paid NPR 17,000 college tuition last Monday.", "EXPENSE EDUCATION 2026-12-28 1700000"),
            example("Received a NPR 5,000 remittance from my brother on December 20.", "INCOME GIFT 2026-12-20 500000"),
            example("Paid the internet bill of NPR 1,350 on 2 November 2026.", "EXPENSE BILLS 2026-11-02 135000"),
            example("Client paid NPR 18,000 for freelance design two weeks ago.", "INCOME BUSINESS 2026-12-17 1800000"),
            example("Bought 4 coffees at 145.50 rupees each.", "EXPENSE FOOD 2026-12-31 58200"),
            example("Paid for 2 movie tickets at NPR 420 each plus a 50 rupee booking fee.", "EXPENSE OTHER 2026-12-31 89000"),
            example("I paid my one-third share of a NPR 1,560 dinner bill yesterday.", "EXPENSE FOOD 2026-12-30 52000"),
            example("Bought a jacket listed at NPR 3,200 with a 15% discount and paid the discounted price.", "EXPENSE SHOPPING 2026-12-31 272000"),
            example("Paid NPR 1,250 for groceries plus 13% VAT.", "EXPENSE GROCERIES 2026-12-31 141250"),
            example("The client transferred my NPR 24,000 freelance payment after withholding 5%.", "INCOME BUSINESS 2026-12-31 2280000"),
            example("Paid the taxi driver 1,000 rupees and got 280 rupees back as change.", "EXPENSE TRANSPORT 2026-12-31 72000"),
            example("Paying for lunch cost me NPR 999.99 split equally among four, and I paid my own share.", "EXPENSE FOOD 2026-12-31 25000"),
            example("Paid NPR 2,500 toward my loan principal and 350 rupees interest in the same loan payment.", "EXPENSE OTHER 2026-12-31 285000"),
            example("Received my 1.2 lakh rupee salary after a flat NPR 2,500 deduction.", "INCOME SALARY 2026-12-31 11750000"),
            example("Yesterday I bought medicine for NPR 820.50 and separately paid NPR 80 for a bus.",
                "EXPENSE HEALTH 2026-12-30 82050", "EXPENSE TRANSPORT 2026-12-30 8000"),
            example("Paid NPR 1,100 for electricity on Dec 22, then today received a separate NPR 150 shop refund.",
                "EXPENSE BILLS 2026-12-22 110000", "INCOME OTHER 2026-12-31 15000"),
            example("Last Friday I bought 3 kg of rice at NPR 85 per kg and paid NPR 40 for the bus home.",
                "EXPENSE GROCERIES 2026-12-25 25500", "EXPENSE TRANSPORT 2026-12-25 4000"),
            example("Got 4500 rupees in freelance income yesterday and paid 1200 for internet today.",
                "INCOME BUSINESS 2026-12-30 450000", "EXPENSE BILLS 2026-12-31 120000"),
            example("A week ago I paid a 1,200 rupee electricity balance, minus 200 prepaid credit, plus a 30 rupee service fee.",
                "EXPENSE BILLS 2026-12-24 103000"),
            example("I will pay NPR 12,000 rent next month."),
            example("How much would 12% tax on NPR 2,000 be?"),
            example("Bought a book but forgot what it cost."),
            example("Paid USD 30 for dinner, actual NPR amount unknown."),
            example("My account balance is NPR 80,000 after checking the app. No new transaction."));
        assertEquals(30, examples.size());
        Process process = new ProcessBuilder(runner, model).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        List<String> failures = new ArrayList<>();
        try (var input = new BufferedOutputStream(process.getOutputStream());
             var output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (int i = 0; i < examples.size(); i++) {
                Example example = examples.get(i);
                List<String> actual;
                List<String> modelOutputs = new ArrayList<>();
                try {
                    actual = signatures(SmartParser.parse(example.prompt(), TODAY, rendered -> {
                        byte[] prompt = rendered.getBytes(StandardCharsets.UTF_8);
                        input.write((prompt.length + "\n").getBytes(StandardCharsets.UTF_8));
                        input.write(prompt);
                        input.flush();
                        String raw = output.readLine();
                        if (raw == null) throw new IOException("Native inference stopped");
                        modelOutputs.add(raw);
                        return raw;
                    }));
                } catch (Exception error) {
                    actual = List.of("Invalid result: " + modelOutputs);
                }
                boolean passed = actual.equals(example.expected());
                String status = (i + 1) + " " + (passed ? "PASS" : "FAIL") + " " + example.prompt();
                System.out.println(status);
                if (!passed) failures.add(status + "\nExpected " + example.expected() + " but got " + actual);
            }
        } finally {
            process.destroy();
        }
        assertEquals(String.join("\n", failures), List.of(), failures);
    }

    private static Example example(String prompt, String... expected) {
        return new Example(prompt, List.of(expected));
    }

    private static List<String> signatures(String raw) throws Exception {
        return signatures(SmartParser.decode(raw, "", TODAY));
    }

    private static List<String> signatures(List<SmartParser.Suggestion> suggestions) {
        List<String> result = new ArrayList<>();
        for (SmartParser.Suggestion suggestion : suggestions) {
            var draft = suggestion.draft();
            result.add(draft.kind() + " " + draft.category() + " " + suggestion.date() + " " + draft.paisa());
        }
        return result;
    }
}
