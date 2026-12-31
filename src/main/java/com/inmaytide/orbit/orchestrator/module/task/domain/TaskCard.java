package com.inmaytide.orbit.orchestrator.module.task.domain;

import java.time.Instant;

public record TaskCard(String id, String title, String description, String source, String businessType,
                   String businessId, String initiatorId, String priority, String completionMode,
                   String groupMode, boolean claimedByMe, boolean claimedByOther,
                   String status, String url, Instant createdAt, Instant dueAt) {}
