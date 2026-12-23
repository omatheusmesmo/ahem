-- The expiry a connection warning was last sent for, so that each expiry is announced once.
ALTER TABLE social_account ADD COLUMN expiry_warned_for timestamptz;
