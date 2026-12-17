CREATE TABLE links (
    code        VARCHAR(16)   PRIMARY KEY,
    target_url  VARCHAR(2048) NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- No IP address and no full user agent: only what the statistics need.
CREATE TABLE clicks (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code           VARCHAR(16) NOT NULL REFERENCES links (code),
    clicked_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    referrer_host  VARCHAR(255)
);

CREATE INDEX idx_clicks_code_time ON clicks (code, clicked_at);
