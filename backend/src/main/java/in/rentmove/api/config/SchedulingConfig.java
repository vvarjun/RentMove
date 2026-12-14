package in.rentmove.api.config;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on @Scheduled jobs (the daily rent reminder run). */
@Configuration @EnableScheduling public class SchedulingConfig {}
