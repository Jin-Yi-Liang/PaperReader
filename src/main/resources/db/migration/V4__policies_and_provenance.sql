CREATE TABLE app_role (
    code VARCHAR(24) PRIMARY KEY,
    all_permissions BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE permission (code VARCHAR(48) PRIMARY KEY);
CREATE TABLE role_permission (
    role_name VARCHAR(24),
    permission_code VARCHAR(48),
    PRIMARY KEY(role_name,permission_code),
    FOREIGN KEY(role_name) REFERENCES app_role(code),
    FOREIGN KEY(permission_code) REFERENCES permission(code)
);
INSERT INTO app_role VALUES ('USER',FALSE),('ADMIN',TRUE);
INSERT INTO permission VALUES
('paper:read'), ('paper:import'), ('library:manage'), ('reader:manage'),
('conversation:manage'), ('model:manage'), ('settings:manage'), ('blog:read'),
('paper:update'), ('paper:delete'), ('role:manage'), ('audit:read'), ('blog:publish');
INSERT INTO role_permission SELECT 'USER',code FROM permission
WHERE code IN ('paper:read','paper:import','library:manage','reader:manage',
               'conversation:manage','model:manage','settings:manage','blog:read');
ALTER TABLE user_role MODIFY role_name VARCHAR(24) NOT NULL,
    ADD CONSTRAINT fk_user_role_code FOREIGN KEY(role_name) REFERENCES app_role(code);

CREATE TABLE model_provider (
    code VARCHAR(48) PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    protocol VARCHAR(60) NOT NULL
);
INSERT INTO model_provider VALUES ('CHAT_COMPLETIONS','OpenAI compatible','chat/completions');
ALTER TABLE model_config
    ADD COLUMN provider VARCHAR(48) NOT NULL DEFAULT 'CHAT_COMPLETIONS',
    ADD COLUMN created DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    ADD CONSTRAINT fk_model_provider FOREIGN KEY(provider) REFERENCES model_provider(code);
ALTER TABLE agent_run
    ADD COLUMN provider VARCHAR(48) NOT NULL DEFAULT 'CHAT_COMPLETIONS',
    ADD COLUMN runtime_version VARCHAR(32) NOT NULL DEFAULT 'reader-1';
ALTER TABLE conversation_resource
    ADD COLUMN source_snapshot TEXT,
    ADD COLUMN resource_type VARCHAR(24) GENERATED ALWAYS AS (
        CASE WHEN external_url IS NOT NULL THEN 'EXTERNAL_SOURCE'
             WHEN locator IS NOT NULL THEN 'SELECTION' ELSE 'PAPER' END
    ) STORED;
UPDATE conversation_resource r JOIN item i ON i.id=r.item
SET source_snapshot=COALESCE((SELECT min(url) FROM source WHERE paper=i.paper),'PRIVATE_PDF');
ALTER TABLE task_resource
    ADD COLUMN title_snapshot TEXT;
UPDATE task_resource g JOIN item i ON i.id=g.item
LEFT JOIN personal f ON f.id=i.personal LEFT JOIN paper p ON p.id=i.paper
SET g.title_snapshot=COALESCE(f.title,p.title);
