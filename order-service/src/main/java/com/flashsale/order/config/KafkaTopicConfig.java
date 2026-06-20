package com.flashsale.order.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {

    @Value("${app.kafka.topics.payment-requested}")
    private String paymentRequestedTopic;

    @Value("${app.kafka.topics.payment-success}")
    private String paymentSuccessTopic;

    @Value("${app.kafka.topics.payment-failed}")
    private String paymentFailedTopic;

    @Value("${app.kafka.partitions:3}")
    private int partitions;

    @Value("${app.kafka.replication-factor:1}")
    private short replicationFactor;

    @Bean
    public NewTopic paymentRequestedTopic() {
        return TopicBuilder.name(paymentRequestedTopic).partitions(partitions).replicas(replicationFactor).build();
    }

    @Bean
    public NewTopic paymentSuccessTopic() {
        return TopicBuilder.name(paymentSuccessTopic).partitions(partitions).replicas(replicationFactor).build();
    }

    @Bean
    public NewTopic paymentFailedTopic() {
        return TopicBuilder.name(paymentFailedTopic).partitions(partitions).replicas(replicationFactor).build();
    }

    @Bean
    public NewTopic paymentSuccessDlt() {
        return TopicBuilder.name(paymentSuccessTopic + ".DLT").partitions(1).replicas(replicationFactor).build();
    }

    @Bean
    public NewTopic paymentFailedDlt() {
        return TopicBuilder.name(paymentFailedTopic + ".DLT").partitions(1).replicas(replicationFactor).build();
    }
}
