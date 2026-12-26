CREATE TABLE custom_foods (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  client_key TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  label_carbs_g REAL NOT NULL,
  label_amount REAL NOT NULL,
  label_unit TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
