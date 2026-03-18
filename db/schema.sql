CREATE TABLE IF NOT EXISTS users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(100) NOT NULL UNIQUE,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'user',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_login_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(255) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS email2print_settings (
    id BIGINT PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    email_account VARCHAR(255) NOT NULL DEFAULT '',
    email_password_enc TEXT NOT NULL DEFAULT '',
    smtp_username VARCHAR(255) NOT NULL DEFAULT '',
    smtp_password_enc TEXT NOT NULL DEFAULT '',
    from_address VARCHAR(255) NOT NULL DEFAULT '',
    imap_server VARCHAR(255) NOT NULL DEFAULT '',
    imap_port INTEGER NOT NULL DEFAULT 993,
    smtp_server VARCHAR(255) NOT NULL DEFAULT '',
    smtp_port INTEGER NOT NULL DEFAULT 587,
    printer_name VARCHAR(255) NOT NULL DEFAULT '',
    sleep_time INTEGER NOT NULL DEFAULT 60,
    confirm_subject VARCHAR(255) NOT NULL DEFAULT 'Your Print Job Confirmation',
    print_email_body BOOLEAN NOT NULL DEFAULT FALSE,
    security_word VARCHAR(255) NOT NULL DEFAULT '',
    allowed_senders TEXT NOT NULL DEFAULT '',
    allowed_attachment_types TEXT NOT NULL DEFAULT '',
    detailed_confirmation BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by BIGINT REFERENCES users(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE email2print_settings ADD COLUMN IF NOT EXISTS security_word VARCHAR(255) NOT NULL DEFAULT '';

INSERT INTO email2print_settings (
    id, enabled, email_account, email_password_enc, smtp_username, smtp_password_enc, from_address,
    imap_server, imap_port, smtp_server, smtp_port, printer_name, sleep_time, confirm_subject,
    print_email_body, security_word, allowed_senders, allowed_attachment_types, detailed_confirmation
)
VALUES (
    1, FALSE, '', '', '', '', '', '', 993, '', 587, '', 60, 'Your Print Job Confirmation',
    FALSE, '', '', 'pdf,txt,doc,docx,ppt,pptx,xls,xlsx,csv,xml,xmlx,jpg,jpeg,png,gif,odt,rtf,ods,odp,html,htm', FALSE
)
ON CONFLICT (id) DO NOTHING;
