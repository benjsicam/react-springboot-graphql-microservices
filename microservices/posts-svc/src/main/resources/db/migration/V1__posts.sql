-- The posts. A post that is not published is a draft, which only its author may read.
CREATE TABLE posts (
    id         UUID        NOT NULL,
    title      TEXT        NOT NULL,
    body       TEXT,
    published  BOOLEAN,
    author     UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL,
    version    INTEGER     NOT NULL DEFAULT 0,

    CONSTRAINT posts_pkey PRIMARY KEY (id)
);

CREATE INDEX posts_title_idx ON posts (title);

CREATE INDEX posts_published_idx ON posts (published);

CREATE INDEX posts_author_idx ON posts (author);
