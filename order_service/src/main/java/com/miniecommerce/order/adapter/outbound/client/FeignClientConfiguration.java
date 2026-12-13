package com.miniecommerce.order.adapter.outbound.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.http.HttpMessageConverters;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

@Configuration(proxyBeanMethods = false)
public class FeignClientConfiguration {
    // WebFlux does not auto-configure the servlet message converters used by OpenFeign.
    @Bean
    public HttpMessageConverters feignHttpMessageConverters(ObjectMapper mapper) {
        return new HttpMessageConverters(new MappingJackson2HttpMessageConverter(mapper));
    }
}
