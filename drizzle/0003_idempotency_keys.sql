ALTER TABLE entries ADD COLUMN client_mutation_id TEXT;
--> statement-breakpoint
CREATE UNIQUE INDEX entries_client_mutation_id_idx ON entries (client_mutation_id);
--> statement-breakpoint
CREATE TABLE processed_mutations (
  mutation_id TEXT PRIMARY KEY,
  action TEXT NOT NULL,
  result_id INTEGER,
  created_at INTEGER NOT NULL
);
