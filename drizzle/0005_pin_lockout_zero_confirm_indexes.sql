ALTER TABLE settings ADD COLUMN pin_failed_count INTEGER NOT NULL DEFAULT 0;
--> statement-breakpoint
ALTER TABLE settings ADD COLUMN pin_locked_until INTEGER;
--> statement-breakpoint
ALTER TABLE custom_foods ADD COLUMN zero_confirmed INTEGER NOT NULL DEFAULT 0;
--> statement-breakpoint
CREATE INDEX IF NOT EXISTS entries_kind_occurred_idx ON entries (kind, occurred_at);
--> statement-breakpoint
CREATE INDEX IF NOT EXISTS entries_occurred_idx ON entries (occurred_at);
