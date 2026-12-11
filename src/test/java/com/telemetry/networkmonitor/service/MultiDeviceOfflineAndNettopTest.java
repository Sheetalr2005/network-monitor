package com.telemetry.networkmonitor.service;

import com.telemetry.networkmonitor.config.MacBookMonitoringProperties;
import com.telemetry.networkmonitor.config.MultiDeviceProperties;
import com.telemetry.networkmonitor.dto.DeviceRegistrationRequest;
import com.telemetry.networkmonitor.dto.DeviceRegistrationResponse;
import com.telemetry.networkmonitor.dto.TelemetryHistoryEntry;
import com.telemetry.networkmonitor.exception.TelemetryIngestionException;
import com.telemetry.networkmonitor.model.DevicePlatform;
import com.telemetry.networkmonitor.model.DeviceStatus;
import com.telemetry.networkmonitor.model.TelemetryRecord;
import com.telemetry.networkmonitor.service.SystemCommandExecutor.CommandResult;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MultiDeviceOfflineAndNettopTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void initValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    @Test
    void usesNettopFallbackForDownloadMbpsWhenNetstatIbytesIsFrozen() {
        AtomicLong nanoClock = new AtomicLong(10_000_000_000L);
        AtomicLong netstatObytes = new AtomicLong(50_000_000L);
        AtomicReference<String> nettopOutput = new AtomicReference<>("""
                ,bytes_in,bytes_out,
                Google Chrome H.100,10000000,500000,
                """);

        SystemCommandExecutor executor = command -> switch (command.get(0)) {
            case "sysctl" -> new CommandResult(true, 0, "8589934592\n");
            case "vm_stat" -> new CommandResult(true, 0, """
                    Mach Virtual Memory Statistics: (page size of 16384 bytes)
                    Pages active: 90000.
                    Pages wired down: 120000.
                    Pages occupied by compressor: 52144.
                    """);
            case "ifconfig" -> new CommandResult(true, 0, """
                    en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST> mtu 1500
                    \tinet 192.168.1.42 netmask 0xffffff00 broadcast 192.168.1.255
                    \tstatus: active
                    """);
            // Simulate frozen Ibytes (stays 454684) while Obytes advances normally
            case "netstat" -> new CommandResult(true, 0, String.format("""
                    Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                    en0        1500  <Link#14>   42:a0:8b:f4:e5:1e      514     0     454684 11589318     0 %d     0
                    """, netstatObytes.get()));
            case "nettop" -> new CommandResult(true, 0, nettopOutput.get());
            case "ping" -> new CommandResult(true, 0, "3 packets transmitted, 3 packets received, 0.0% packet loss\n");
            default -> new CommandResult(false, 1, "");
        };

        MacBookMonitoringProperties props = new MacBookMonitoringProperties();
        MacOsTelemetryCollectorService collector = new MacOsTelemetryCollectorService(
                props,
                executor,
                () -> 0.30,
                nanoClock::get,
                () -> "MacBook-1.local",
                Clock.fixed(Instant.parse("2026-12-09T11:00:00Z"), ZoneOffset.UTC));

        TelemetryRecord first = collector.collectSnapshot();
        assertThat(first.getDownloadBandwidthMbps()).isNull();
        assertThat(first.getUploadBandwidthMbps()).isNull();

        // Advance 10s: netstat Ibytes stays 454684 (frozen), nettop sees +12.5 MB in (10.0 Mbps)
        // plus a newly spawned curl process with +6.25 MB in (5.0 Mbps) => 15.0 Mbps total down!
        nanoClock.addAndGet(10_000_000_000L);
        netstatObytes.addAndGet(2_500_000L); // +2.5 MB over 10s => 2.0 Mbps up
        nettopOutput.set("""
                ,bytes_in,bytes_out,
                Google Chrome H.100,22500000,1500000,
                curl.205,6250000,1200,
                """);

        TelemetryRecord second = collector.collectSnapshot();
        assertThat(second.getDownloadBandwidthMbps()).isEqualTo(15.0);
        assertThat(second.getUploadBandwidthMbps()).isEqualTo(2.0);
        assertThat(second.getNetworkBandwidth()).isEqualTo(17.0);
        assertThat(second.getPlatform()).isEqualTo(DevicePlatform.MACOS);
    }

    @Test
    void marksSilentDeviceOfflineAfterTimeoutWithoutAffectingActiveDevices() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-09T11:00:00Z"));
        MultiDeviceProperties props = new MultiDeviceProperties();
        props.setOfflineTimeoutMs(30_000L);

        TelemetryService service = new TelemetryService(
                JsonMapper.builder().build(),
                validator,
                "macos",
                props,
                clock);

        TelemetryRecord mac = new TelemetryRecord(
                "MACBOOK-01",
                "MacBook-1",
                "192.168.1.10",
                clock.instant(),
                30.0,
                50.0,
                10.0,
                0.0,
                DeviceStatus.ONLINE);
        mac.setPlatform(DevicePlatform.MACOS);
        service.ingestTelemetry(mac);

        TelemetryRecord phone = new TelemetryRecord(
                "IOS-01",
                "iPhone",
                "192.168.1.20",
                clock.instant(),
                null,
                null,
                null,
                null,
                DeviceStatus.ONLINE);
        phone.setPlatform(DevicePlatform.IOS);
        phone.setNetworkInterface("SAFARI_WEB");
        phone.setBrowserName("Safari");
        phone.setScreenWidth(393);
        phone.setScreenHeight(852);
        phone.setBackendLatencyMs(11.5);
        service.ingestTelemetry(phone);

        // Advance 20s and refresh only MacBook -> both are still within 30s timeout
        clock.advanceSeconds(20);
        mac.setTimestamp(clock.instant());
        service.ingestTelemetry(mac);

        List<TelemetryRecord> midCheck = service.getLoadedRecords();
        assertThat(midCheck).allMatch(d -> d.getDeviceStatus() == DeviceStatus.ONLINE);

        // Advance another 15s (35s total since phone's lastSeen, 15s since MacBook's)
        clock.advanceSeconds(15);
        TelemetryRecord macAfter = service.getDeviceById("MACBOOK-01");
        TelemetryRecord phoneAfter = service.getDeviceById("IOS-01");

        assertThat(macAfter.getDeviceStatus()).isEqualTo(DeviceStatus.ONLINE);
        assertThat(macAfter.getCpuUsage()).isEqualTo(30.0);

        assertThat(phoneAfter.getDeviceStatus()).isEqualTo(DeviceStatus.OFFLINE);
        assertThat(phoneAfter.getConnected()).isFalse();
        assertThat(phoneAfter.getStale()).isTrue();
        assertThat(phoneAfter.getConnectionState()).isEqualTo("STALE_BACKGROUNDED");
        assertThat(phoneAfter.getBrowserName()).isEqualTo("Safari");
        assertThat(phoneAfter.getScreenWidth()).isEqualTo(393);
        assertThat(phoneAfter.getBackendLatencyMs()).isNull();
    }

    @Test
    void reactivatesStaleDevicePreservingHistoryKeepsSameIpPhonesSeparateAndSupersedesConfirmedDuplicate() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-09T11:00:00Z"));
        MultiDeviceProperties props = new MultiDeviceProperties();
        props.setOfflineTimeoutMs(30_000L);

        TelemetryService service = new TelemetryService(
                JsonMapper.builder().build(),
                validator,
                "macos",
                props,
                clock);

        // Register first iPhone and record historical telemetry, then let it become STALE_BACKGROUNDED
        DeviceRegistrationRequest firstReg = new DeviceRegistrationRequest();
        firstReg.setDeviceId("IPHONE-275096");
        firstReg.setDeviceName("iPhone (Safari)");
        firstReg.setPlatform(DevicePlatform.IOS);
        service.registerDevice(firstReg, "192.168.1.8");

        TelemetryRecord firstSample = new TelemetryRecord(
                "IPHONE-275096", "iPhone (Safari)", "192.168.1.8", clock.instant(),
                null, null, null, null, DeviceStatus.ONLINE);
        firstSample.setPlatform(DevicePlatform.IOS);
        firstSample.setPageVisible(false);
        firstSample.setBackendLatencyMs(14.0);
        service.ingestTelemetry(firstSample);

        // Advance past timeout -> STALE_BACKGROUNDED
        clock.advanceSeconds(45);
        TelemetryRecord staleCheck = service.getDeviceById("IPHONE-275096");
        assertThat(staleCheck.getConnectionState()).isEqualTo("STALE_BACKGROUNDED");
        assertThat(staleCheck.getStale()).isTrue();
        assertThat(staleCheck.getConnected()).isFalse();

        // Repeated registration reactivates the existing device record immediately without duplicating it
        DeviceRegistrationResponse reactivated = service.registerDevice(firstReg, "192.168.1.8");
        assertThat(reactivated.connected()).isTrue();
        assertThat(service.getLoadedRecords()).hasSize(1);
        TelemetryRecord activePhone = service.getDeviceById("IPHONE-275096");
        assertThat(activePhone.getConnectionState()).isEqualTo("CONNECTED");
        assertThat(activePhone.getConnected()).isTrue();
        assertThat(activePhone.getStale()).isFalse();
        assertThat(activePhone.getPageVisible()).isTrue();
        assertThat(service.getDeviceHistory("IPHONE-275096", 60)).hasSize(1);

        // Explicitly DISCONNECT stays distinct from STALE_BACKGROUNDED
        service.disconnectDevice("IPHONE-275096");
        assertThat(service.getDeviceById("IPHONE-275096").getConnectionState()).isEqualTo("DISCONNECTED");

        // Reconnect again with same ID, and also connect a second physical phone behind the same IP (NAT/Wi-Fi)
        clock.advanceSeconds(10);
        service.registerDevice(firstReg, "192.168.1.8");
        TelemetryRecord newerSample = new TelemetryRecord(
                "IPHONE-275096", "iPhone (Safari)", "192.168.1.8", clock.instant(),
                null, null, null, null, DeviceStatus.ONLINE);
        newerSample.setPlatform(DevicePlatform.IOS);
        newerSample.setBackendLatencyMs(12.0);
        service.ingestTelemetry(newerSample);

        DeviceRegistrationRequest secondPhoneReg = new DeviceRegistrationRequest();
        secondPhoneReg.setDeviceId("IPHONE-416427");
        secondPhoneReg.setDeviceName("iPhone (Safari)");
        secondPhoneReg.setPlatform(DevicePlatform.IOS);
        service.registerDevice(secondPhoneReg, "192.168.1.8");

        TelemetryRecord secondSample = new TelemetryRecord(
                "IPHONE-416427", "iPhone (Safari)", "192.168.1.8", clock.instant().plusSeconds(10),
                null, null, null, null, DeviceStatus.ONLINE);
        secondSample.setPlatform(DevicePlatform.IOS);
        secondSample.setBackendLatencyMs(9.5);
        clock.advanceSeconds(10);
        service.ingestTelemetry(secondSample);

        // Two distinct devices sharing 192.168.1.8 MUST remain separate until explicitly superseded
        assertThat(service.getLoadedRecords()).hasSize(2);

        // Self-supersede must fail cleanly
        assertThatThrownBy(() -> service.supersedeDevice("IPHONE-416427", "IPHONE-416427"))
                .isInstanceOf(TelemetryIngestionException.class);

        // Explicitly supersede confirmed duplicate IPHONE-275096 into canonical IPHONE-416427
        DeviceRegistrationResponse superseded = service.supersedeDevice("IPHONE-275096", "IPHONE-416427");
        assertThat(superseded.deviceId()).isEqualTo("IPHONE-275096");
        assertThat(superseded.connected()).isFalse();
        assertThat(superseded.message()).contains("Superseded duplicate device IPHONE-275096 into IPHONE-416427");
        assertThat(superseded.message()).contains("2 history sample(s) preserved");

        assertThat(service.getLoadedRecords()).extracting(TelemetryRecord::getDeviceId)
                .containsExactly("IPHONE-416427");
        List<TelemetryHistoryEntry> mergedHistory = service.getDeviceHistory("IPHONE-416427", 60);
        assertThat(mergedHistory).hasSize(3);
        assertThat(mergedHistory.get(0).getBackendLatencyMs()).isEqualTo(14.0);
        assertThat(mergedHistory.get(1).getBackendLatencyMs()).isEqualTo(12.0);
        assertThat(mergedHistory.get(2).getBackendLatencyMs()).isEqualTo(9.5);
    }

    @Test
    void supportsIpadAndroidTabletAndDesktopBrowsersWhileKeepingMacBookPrimaryHistorySeparate() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-10T04:15:00Z"));
        MultiDeviceProperties props = new MultiDeviceProperties();
        props.setOfflineTimeoutMs(30_000L);

        TelemetryService service = new TelemetryService(
                JsonMapper.builder().build(),
                validator,
                "macos",
                props,
                clock);

        DeviceRegistrationRequest ipadReg = new DeviceRegistrationRequest();
        ipadReg.setDeviceId("IPAD-100200");
        ipadReg.setDeviceName("Study iPad");
        ipadReg.setPlatform(DevicePlatform.IPADOS);
        ipadReg.setDeviceType("TABLET");
        ipadReg.setNetworkInterface("SAFARI_WEB");
        DeviceRegistrationResponse ipadResp = service.registerDevice(ipadReg, "192.168.1.50");
        assertThat(ipadResp.platform()).isEqualTo(DevicePlatform.IPADOS);
        assertThat(ipadResp.deviceType()).isEqualTo("TABLET");

        DeviceRegistrationRequest androidTabReg = new DeviceRegistrationRequest();
        androidTabReg.setDeviceId("ANDROID-TABLET-300400");
        androidTabReg.setDeviceName("Android Tablet");
        androidTabReg.setPlatform(DevicePlatform.ANDROID);
        androidTabReg.setDeviceType("TABLET");
        androidTabReg.setNetworkInterface("CHROME_WEB");
        DeviceRegistrationResponse androidResp = service.registerDevice(androidTabReg, "192.168.1.51");
        assertThat(androidResp.platform()).isEqualTo(DevicePlatform.ANDROID);
        assertThat(androidResp.deviceType()).isEqualTo("TABLET");

        // Windows & macOS desktop browsers stay classified as browser sessions rather than primary Mac collector
        DeviceRegistrationRequest macBrowserReg = new DeviceRegistrationRequest();
        macBrowserReg.setDeviceId("MACOS-BROWSER-500600");
        macBrowserReg.setDeviceName("macOS Browser");
        macBrowserReg.setPlatform(DevicePlatform.MACOS);
        macBrowserReg.setDeviceType("DESKTOP_BROWSER");
        macBrowserReg.setNetworkInterface("CHROME_WEB");
        service.registerDevice(macBrowserReg, "192.168.1.52");

        TelemetryRecord macNative = new TelemetryRecord(
                "MACBOOK-01", "MacBook-1", "192.168.1.10", clock.instant(),
                24.0, 50.0, 12.0, 0.0, DeviceStatus.ONLINE);
        macNative.setPlatform(DevicePlatform.MACOS);
        macNative.setDeviceType("MACBOOK");
        macNative.setNetworkInterface("en0");
        service.ingestTelemetry(macNative);

        assertThat(service.getRecentHistory(10)).hasSize(1);
        assertThat(service.getRecentHistory(10).get(0).getCpuUsage()).isEqualTo(24.0);

        // After timeout, desktop browser uses STALE_BACKGROUNDED while native Mac collector uses STALE
        clock.advanceSeconds(40);
        assertThat(service.getDeviceById("MACOS-BROWSER-500600").getConnectionState()).isEqualTo("STALE_BACKGROUNDED");
        assertThat(service.getDeviceById("ANDROID-TABLET-300400").getConnectionState()).isEqualTo("STALE_BACKGROUNDED");
        assertThat(service.getDeviceById("IPAD-100200").getConnectionState()).isEqualTo("STALE_BACKGROUNDED");
        assertThat(service.getDeviceById("MACBOOK-01").getConnectionState()).isEqualTo("STALE");
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initial) {
            this.instant = initial;
        }

        void advanceSeconds(long seconds) {
            this.instant = this.instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
