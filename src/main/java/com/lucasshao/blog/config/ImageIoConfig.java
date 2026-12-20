package com.lucasshao.blog.config;

import jakarta.annotation.PostConstruct;
import javax.imageio.ImageIO;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ImageIoConfig {

    @PostConstruct
    public void registerPlugins() {
        ImageIO.scanForPlugins();
    }
}
