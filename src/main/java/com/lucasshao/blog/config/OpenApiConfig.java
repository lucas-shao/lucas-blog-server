package com.lucasshao.blog.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI().info(new Info()
                .title("lucas.shao Blog API")
                .version("1.0.0")
                .description("Public and admin APIs for the 卢卡斯少 personal blog. All timestamps use Asia/Shanghai (+08:00). Public sitemap: GET /sitemap.xml."));
    }
}
