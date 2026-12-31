package com.inmaytide.orbit.orchestrator.module.task.domain;

import java.util.List;

public record TaskViewer(String tenant, String user, List<String> groups) {}
