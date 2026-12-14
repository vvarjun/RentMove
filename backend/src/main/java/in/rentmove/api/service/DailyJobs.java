package in.rentmove.api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Once-a-day housekeeping (rent reminders run on their own schedule in {@link RentReminderService}).
 * Each step is independent: one failing is logged and the others still run. Steps queue emails with
 * dedupe keys, so running twice on the same day sends nothing new.
 */
@Service
public class DailyJobs {
 private static final Logger log = LoggerFactory.getLogger(DailyJobs.class);
 private final boolean enabled;
 private final DepositService deposits;
 private final TenancyService tenancies;
 private final MaintenanceService maintenance;
 private final SavedSearchService savedSearches;
 private final in.rentmove.api.security.SessionTokens sessions;

 public DailyJobs(@Value("${app.jobs.enabled:true}") boolean enabled, DepositService deposits, TenancyService tenancies,
                  MaintenanceService maintenance, SavedSearchService savedSearches, in.rentmove.api.security.SessionTokens sessions) {
  this.enabled = enabled; this.deposits = deposits; this.tenancies = tenancies; this.maintenance = maintenance;
  this.savedSearches = savedSearches; this.sessions = sessions;
 }

 @Scheduled(cron = "${app.jobs.cron:0 30 9 * * *}", zone = "Asia/Kolkata")
 public void scheduled() {
  if (enabled) log.info("Daily jobs: {}", run(DepositService.today()));
 }

 /** Runs every step for the given day and returns how much each did. */
 public Map<String, Integer> run(LocalDate today) {
  Map<String, Integer> done = new LinkedHashMap<>();
  step(done, "upcomingInvoices", today, tenancies::generateUpcomingInvoices);
  step(done, "lateFees", today, tenancies::applyLateFees);
  step(done, "renewalOffers", today, tenancies::offerRenewals);
  step(done, "depositRefundReminders", today, deposits::remindOverdueRefunds);
  // A run for a past or future date (admins testing) measures repair response times at the end of that day.
  step(done, "repairReminders", today, d -> maintenance.remindOverdue(d.equals(DepositService.today()) ? java.time.Instant.now()
    : d.atTime(23, 59).atZone(DepositRules.INDIA).toInstant()));
  step(done, "savedSearchAlerts", today, savedSearches::sendAlerts);
  step(done, "expiredSessions", today, d -> sessions.prune());
  return done;
 }

 private void step(Map<String, Integer> done, String name, LocalDate today, ToIntFunction<LocalDate> job) {
  try { done.put(name, job.applyAsInt(today)); }
  catch (RuntimeException e) { done.put(name, -1); log.warn("Daily job {} failed: {}", name, e.toString()); }
 }
}
