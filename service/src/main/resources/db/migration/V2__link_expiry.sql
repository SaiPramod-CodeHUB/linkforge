-- Additive and nullable: existing links keep NULL, which means "never expires", and the
-- previous version of the service can still run against this schema during a rollback.
ALTER TABLE links ADD COLUMN expires_at TIMESTAMP WITH TIME ZONE;
