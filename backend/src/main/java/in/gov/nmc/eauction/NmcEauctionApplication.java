package in.gov.nmc.eauction;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class NmcEauctionApplication {
    public static void main(String[] args) {
        SpringApplication.run(NmcEauctionApplication.class, args);
    }
}

