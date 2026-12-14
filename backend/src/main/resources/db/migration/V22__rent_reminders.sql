-- V22: rent reminders.
-- A daily job in the API (RentReminderService) emails tenants before and after a rent invoice is due,
-- through the notification_outbox from V19. Each reminder has a dedupe key such as
-- 'RENT:<invoice id>:DUE_SOON', so a re-run, a second API instance or a missed day never sends twice.

-- Owners can switch automatic reminders off per tenancy. Manual "send reminder" still works.
ALTER TABLE agreements ADD COLUMN rent_reminders_enabled BOOLEAN NOT NULL DEFAULT TRUE;

-- When the last reminder for an invoice was queued (automatic or manual), shown on the Rent page.
ALTER TABLE rent_invoices ADD COLUMN last_reminder_at TIMESTAMPTZ;
