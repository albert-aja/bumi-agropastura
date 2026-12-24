package com.bumi.agropastura;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@MapperScan({"com.bumi.agropastura.mapper", "com.bumi.agropastura.gis.mapper",
        "com.bumi.agropastura.fertilizer.mapper"})
@ConfigurationPropertiesScan
public class BumiAgropasturaApplication {
    public static void main(String[] args) {
        SpringApplication.run(BumiAgropasturaApplication.class, args);
    }
}
