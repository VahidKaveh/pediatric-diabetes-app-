CREATE TABLE pin_attempts (
  viewer_key TEXT PRIMARY KEY,
  failed_count INTEGER NOT NULL DEFAULT 0,
  lock_count INTEGER NOT NULL DEFAULT 0,
  locked_until INTEGER,
  updated_at INTEGER NOT NULL
);
