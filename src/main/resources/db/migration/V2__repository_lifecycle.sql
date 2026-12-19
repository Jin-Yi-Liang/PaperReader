-- Import history and cleanup state survive a process restart.
ALTER TABLE import_task
  ADD COLUMN created TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  ADD INDEX import_history (uid, id);

ALTER TABLE cleanup
  ADD COLUMN next_attempt DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  ADD INDEX cleanup_due (next_attempt);

ALTER TABLE audit
  ADD COLUMN title_before TEXT,
  ADD COLUMN title_after TEXT,
  ADD COLUMN hash_before CHAR(64),
  ADD COLUMN hash_after CHAR(64),
  ADD COLUMN affected_items INT;
