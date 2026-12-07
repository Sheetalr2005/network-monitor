package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.service.SystemCommandExecutor.CommandResult;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class ProcessCommandExecutorTest {

    private final ProcessCommandExecutor executor = new ProcessCommandExecutor();

    @Test
    void executesValidCommandSuccessfully() {
        CommandResult result = executor.execute(List.of("echo", "telemetry-ok"));

        assertThat(result.success()).isTrue();
        assertThat(result.exitCode()).isZero();
        assertThat(result.output().trim()).isEqualTo("telemetry-ok");
    }

    @Test
    void capturesNonZeroExitCodeAndOutput() {
        CommandResult result = executor.execute(List.of("sh", "-c", "echo err-output && exit 7"));

        assertThat(result.success()).isFalse();
        assertThat(result.exitCode()).isEqualTo(7);
        assertThat(result.output()).contains("err-output");
    }

    @Test
    void handlesMissingCommandAndEmptyInputSafely() {
        CommandResult missing = executor.execute(List.of("nonexistent-command-xyz-99999"));
        CommandResult empty = executor.execute(List.of());
        CommandResult nullCmd = executor.execute(null);

        assertThat(missing.success()).isFalse();
        assertThat(missing.exitCode()).isEqualTo(-1);
        assertThat(empty.success()).isFalse();
        assertThat(nullCmd.success()).isFalse();
    }

    @Test
    void enforcesTimeoutAndDestroysHangingProcessWithoutBlocking() {
        CommandResult result = assertTimeoutPreemptively(Duration.ofSeconds(3), () ->
                executor.execute(List.of("sh", "-c", "echo started; exec sleep 10"), 200L));

        assertThat(result.success()).isFalse();
        assertThat(result.exitCode()).isEqualTo(-1);
    }
}
