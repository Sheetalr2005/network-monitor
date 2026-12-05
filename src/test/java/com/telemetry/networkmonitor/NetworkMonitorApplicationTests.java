package com.telemetry.networkmonitor;

import com.telemetry.networkmonitor.service.TelemetryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class NetworkMonitorApplicationTests {

	@Autowired
	private TelemetryService telemetryService;

	@Test
	void contextLoadsAndPopulatesSampleTelemetry() {
		assertThat(telemetryService.getLoadedRecords()).hasSize(6);
	}

}
