-- The comments. The comments of a draft are its author's alone to read: each comment records whether its post is a
-- draft, and who wrote the post (see setPostVisibility).
CREATE TABLE comments (
    id          UUID        NOT NULL,
    text        TEXT,
    author      UUID,
    post        UUID,
    post_draft  BOOLEAN     NOT NULL DEFAULT false,
    post_author UUID,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMPTZ NOT NULL,
    version     INTEGER     NOT NULL DEFAULT 0,

    CONSTRAINT comments_pkey PRIMARY KEY (id)
);

CREATE INDEX comments_author_idx ON comments (author);

CREATE INDEX comments_post_idx ON comments (post);

CREATE INDEX comments_post_author_idx ON comments (post_author);
