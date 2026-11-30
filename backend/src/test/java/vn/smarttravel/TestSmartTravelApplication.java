package vn.smarttravel;

import org.springframework.boot.SpringApplication;

public class TestSmartTravelApplication {

	public static void main(String[] args) {
		SpringApplication.from(SmartTravelApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
