package com.marketscout.fetch;

import org.apache.hc.core5.ssl.SSLContexts;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.net.ssl.SSLContext;

@Configuration
public class TestFetchConfig {

    @Bean
    public SSLContext testSslContext() throws Exception {
        return SSLContexts.custom()
                .loadTrustMaterial((chain, authType) -> true)
                .build();
    }
}
