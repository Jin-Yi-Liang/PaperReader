ALTER TABLE conversation
  ADD COLUMN renamed_title VARCHAR(80),
  ADD COLUMN pinned BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE conversation_resource ADD COLUMN chapter_title VARCHAR(161);

ALTER TABLE message ADD COLUMN created DATETIME(6) NULL;
ALTER TABLE message MODIFY COLUMN created DATETIME(6) NULL DEFAULT CURRENT_TIMESTAMP(6);

ALTER TABLE item
  ADD COLUMN deleted_at DATETIME(6),
  ADD COLUMN trash_closed_at DATETIME(6),
  ADD COLUMN library_paper BIGINT GENERATED ALWAYS AS (IF(deleted_at IS NULL, paper, NULL)) VIRTUAL,
  ADD UNIQUE INDEX item_active_paper (uid, library_paper),
  ADD INDEX item_trash (uid, deleted_at),
  ADD INDEX item_paper_history (uid, paper, deleted_at);

ALTER TABLE item DROP INDEX uid;
