package com.telemetry.windows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Measures ICMP packet loss on Windows using {@code ping -n <count> -w <timeoutMs> <target>}.
 */
public class WindowsPingProbe {

    private static final Pattern LOSS_PATTERN = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)%\\s*loss");

    public Double measurePacketLoss(String target, int count, int timeoutMs) {
        if (target == null || target.isBlank()) {
            return null;
        }
        List<String> command = List.of(
                "ping",
                "-n", String.valueOf(count),
                "-w", String.valueOf(timeoutMs),
                target);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        try {
            Process process = builder.start();
            long budgetMs = Math.min(20_000L, (long) count * (timeoutMs + 1000L) + 2000L);
            boolean finished = process.waitFor(budgetMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return null;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return parsePacketLossOutput(output);
        } catch (IOException ex) {
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static Double parsePacketLossOutput(String output) {
        if (output == null || output.isBlank()) {
            return null;
        }
        Matcher matcher = LOSS_PATTERN.matcher(output);
        if (!matcher.find()) {
            return null;
        }
        try {
            double loss = Double.parseDouble(matcher.group(1));
            if (!Double.isFinite(loss)) {
                return null;
            }
            return Math.round(Math.max(0.0, Math.min(100.0, loss)) * 100.0) / 100.0;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
