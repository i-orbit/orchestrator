package com.inmaytide.orbit.orchestrator.module.task.listener;

import com.inmaytide.orbit.framework.core.domain.dto.TaskEvent;
import com.inmaytide.orbit.orchestrator.module.task.service.TaskService;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class TaskListener {
    private final ObjectMapper mapper;
    private final TaskService tasks;

    /** Validates the Kafka record key before forwarding the command for transactional processing. */
    @KafkaListener(autoStartup = "${spring.kafka.listener.auto-startup:true}", topics = TaskEvent.TOPIC,
            groupId = "core-tasks", containerFactory = "taskKafkaFactory",
            properties = "auto.offset.reset=earliest")
    public void consume(ConsumerRecord<String, String> record) {
        TaskEvent e = mapper.readValue(record.value(), TaskEvent.class);
        if (e == null || !e.taskId().equals(record.key())) {
            throw new IllegalArgumentException("Expected task ID as Kafka key");
        }
        tasks.consume(e);
    }
}
