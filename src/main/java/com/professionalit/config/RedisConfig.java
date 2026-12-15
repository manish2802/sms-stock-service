package com.professionalit.config;

import java.time.Duration;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

@Configuration
@EnableCaching
public class RedisConfig {

	@Bean
    public RedisCacheConfiguration cacheConfiguration() {
        return RedisCacheConfiguration
                .defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(5));
    }

//	@Bean
//	public RedisTemplate<String, Object> redisTemplate(
//	        RedisConnectionFactory connectionFactory) {
//
//	    RedisTemplate<String, Object> template =
//	            new RedisTemplate<>();
//
//	    template.setConnectionFactory(connectionFactory);
//
//	    template.setDefaultSerializer(
//	            new GenericJackson2JsonRedisSerializer());
//
//	    return template;
//	}
	
	 @Bean
	    public RedisTemplate<String, Object> redisTemplate(
	            RedisConnectionFactory connectionFactory) {

	        ObjectMapper objectMapper = new ObjectMapper();
	        objectMapper.registerModule(new JavaTimeModule());
	        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

	        GenericJackson2JsonRedisSerializer jsonSerializer =
	                new GenericJackson2JsonRedisSerializer(objectMapper);

	        RedisTemplate<String, Object> template = new RedisTemplate<>();

	        template.setConnectionFactory(connectionFactory);
	        template.setKeySerializer(new StringRedisSerializer());
	        template.setHashKeySerializer(new StringRedisSerializer());
	        template.setValueSerializer(jsonSerializer);
	        template.setHashValueSerializer(jsonSerializer);

	        template.afterPropertiesSet();

	        return template;
	    }
}
