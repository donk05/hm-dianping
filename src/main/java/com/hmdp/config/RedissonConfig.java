package com.hmdp.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedissonConfig {
    @Value("${spring.redis.host:127.0.0.1}")
    private String host;
    @Value("${spring.redis.port:6379}")
    private int port;
    @Value("${spring.redis.password:}")
    private String password;

    @Bean
    public RedissonClient redissonClient(){
        //配置
        Config config = new Config();
        org.redisson.config.SingleServerConfig singleServer = config
                .useSingleServer()
                .setAddress("redis://" + host + ":" + port);
        if (password != null && !password.isEmpty()) {
            singleServer.setPassword(password);
        }

        //创建redissonCLient对象
        return Redisson.create(config);
    }
}
