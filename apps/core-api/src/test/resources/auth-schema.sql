DROP TABLE IF EXISTS sys_user CASCADE;

CREATE TABLE sys_user (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    role VARCHAR(32) NOT NULL,
    status SMALLINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_sys_user_role CHECK (role IN ('ADMIN', 'APPROVER', 'VIEWER')),
    CONSTRAINT ck_sys_user_status CHECK (status IN (0, 1))
);
