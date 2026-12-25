package com.bumi.agropastura.config;

import com.bumi.agropastura.iot.ingest.IngestWebConfig;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** What the generated API description cannot read from the controllers: the title and who has to log in how. */
@Configuration
public class OpenApiConfig {

    private static final String USER = "userToken", SERIAL = "deviceSerial", KEY = "deviceKey";

    @Bean
    OpenAPI apiDescription() {
        return new OpenAPI()
                .info(new Info().title("Bumi Agropastura API").version("v1").description(
                        "Farm operations API. Advisory only: no route commands a pump, valve or other machine. "
                                + "Routes take a Supabase user token and name the farm in the path; a farm you cannot "
                                + "see answers 403. Device ingest routes take the device's serial and key instead."))
                .components(new Components()
                        .addSecuritySchemes(USER, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").bearerFormat("JWT"))
                        .addSecuritySchemes(SERIAL, deviceHeader("X-Device-Serial"))
                        .addSecuritySchemes(KEY, deviceHeader("X-Device-Key")))
                .addSecurityItem(new SecurityRequirement().addList(USER));
    }

    private static SecurityScheme deviceHeader(String name) {
        return new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name(name);
    }

    @Bean
    OpenApiCustomizer deviceRoutesUseDeviceKeys() {
        return api -> {
            for (String path : new String[]{IngestWebConfig.PATH, IngestWebConfig.POSITIONS_PATH}) {
                api.getPaths().get(path).getPost()
                        .setSecurity(List.of(new SecurityRequirement().addList(SERIAL).addList(KEY)));
            }
        };
    }
}
