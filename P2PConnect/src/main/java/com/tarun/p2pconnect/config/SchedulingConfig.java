package com.tarun.p2pconnect.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on @Scheduled methods (used by the storage cleanup job). */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
