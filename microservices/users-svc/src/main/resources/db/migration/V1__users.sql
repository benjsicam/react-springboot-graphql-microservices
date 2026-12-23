-- The users. One account per email: the unique index keeps two signups (or email changes) that race each other from
-- both taking the same email.
CREATE TABLE users (
    id         UUID         NOT NULL,
    name       TEXT,
    email      TEXT,
    password   TEXT,
    age        INTEGER,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ  NOT NULL,
    version    INTEGER      NOT NULL DEFAULT 0,

    CONSTRAINT users_pkey PRIMARY KEY (id)
);

CREATE INDEX users_name_idx ON users (name);

CREATE UNIQUE INDEX users_email_key ON users (email);
