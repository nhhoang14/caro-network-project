package com.caroclub.config;

import com.caroclub.websocket.CaroSocketHandler;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class SocketConfig implements WebSocketConfigurer {
    private final CaroSocketHandler handler;
    public SocketConfig(CaroSocketHandler handler) {
        this.handler = handler;
    }
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Allow connections from any origin for the LAN demo.
        registry.addHandler(handler, "/ws").setAllowedOriginPatterns("*");
    }
    @Bean public ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(8192);
        container.setMaxBinaryMessageBufferSize(8192);
        return container;
    }
}
