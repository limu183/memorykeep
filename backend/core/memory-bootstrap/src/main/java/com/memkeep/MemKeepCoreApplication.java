package com.memkeep;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MemKeepCoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(MemKeepCoreApplication.class, args);
    }
}
