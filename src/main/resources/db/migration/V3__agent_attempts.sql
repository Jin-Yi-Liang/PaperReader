-- A prior answer is eligible for a follow-up only along its authorised dialogue chain.
ALTER TABLE agent_task
    ADD COLUMN answer_message BIGINT UNIQUE,
    ADD COLUMN previous_task BIGINT,
    ADD COLUMN revoked BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN error_code VARCHAR(32),
    ADD CONSTRAINT fk_agent_answer FOREIGN KEY (answer_message) REFERENCES message(id),
    ADD CONSTRAINT fk_agent_previous FOREIGN KEY (previous_task) REFERENCES agent_task(id),
    ADD INDEX ix_agent_conversation_status (conversation, status, id);

ALTER TABLE agent_run
    ADD COLUMN model_id BIGINT,
    ADD COLUMN endpoint TEXT,
    ADD COLUMN error_code VARCHAR(32);

-- External public links are citations. They never grant library access.
ALTER TABLE conversation_resource ADD COLUMN external_url VARCHAR(512);
