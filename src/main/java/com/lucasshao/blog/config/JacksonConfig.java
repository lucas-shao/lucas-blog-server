package com.lucasshao.blog.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.lucasshao.blog.common.Times;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.TimeZone;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JacksonConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jacksonCustomizer() {
        return builder -> {
            builder.timeZone(TimeZone.getTimeZone(Times.SHANGHAI));
            builder.serializationInclusion(JsonInclude.Include.ALWAYS);
            SimpleModule module = new SimpleModule();
            module.addSerializer(OffsetDateTime.class, new JsonSerializer<>() {
                @Override
                public void serialize(OffsetDateTime value, JsonGenerator gen, SerializerProvider serializers)
                        throws IOException {
                    OffsetDateTime shanghai = value.atZoneSameInstant(Times.SHANGHAI).toOffsetDateTime();
                    gen.writeString(Times.ISO_OFFSET.format(shanghai));
                }
            });
            builder.modulesToInstall(module);
        };
    }
}
