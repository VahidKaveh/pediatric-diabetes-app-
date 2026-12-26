DROP TABLE IF EXISTS entry_details;
--> statement-breakpoint
DROP TABLE IF EXISTS entries;
--> statement-breakpoint
CREATE TABLE entries (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  kind TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'done',
  occurred_at INTEGER NOT NULL,
  payload TEXT NOT NULL,
  history TEXT NOT NULL DEFAULT '[]',
  deleted_at INTEGER,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
--> statement-breakpoint
CREATE TABLE settings (
  id INTEGER PRIMARY KEY,
  payload TEXT NOT NULL,
  pin_hash TEXT,
  updated_at INTEGER NOT NULL
);
--> statement-breakpoint
CREATE TABLE settings_history (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  changed_at INTEGER NOT NULL,
  actor TEXT NOT NULL,
  reason TEXT NOT NULL,
  doctor_confirmed INTEGER NOT NULL DEFAULT 0,
  before_payload TEXT NOT NULL,
  after_payload TEXT NOT NULL
);
--> statement-breakpoint
CREATE TABLE favorites (
  food_id TEXT PRIMARY KEY,
  created_at INTEGER NOT NULL
);
--> statement-breakpoint
CREATE TABLE usual_meals (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  items TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
--> statement-breakpoint
CREATE TABLE education_progress (
  card_id TEXT PRIMARY KEY,
  read_at INTEGER NOT NULL
);
