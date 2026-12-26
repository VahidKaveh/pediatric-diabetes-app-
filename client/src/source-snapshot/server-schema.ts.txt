import { integer, real, sqliteTable, text } from "drizzle-orm/sqlite-core";

export const entries = sqliteTable("entries", {
  id: integer("id").primaryKey({ autoIncrement: true }),
  kind: text("kind", { enum: ["glucose", "meal", "basal", "hypo", "note"] }).notNull(),
  status: text("status").notNull().default("done"),
  occurredAt: integer("occurred_at", { mode: "timestamp_ms" }).notNull(),
  payload: text("payload").notNull(),
  clientMutationId: text("client_mutation_id").unique(),
  history: text("history").notNull().default("[]"),
  deletedAt: integer("deleted_at", { mode: "timestamp_ms" }),
  createdAt: integer("created_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
  updatedAt: integer("updated_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

export const settings = sqliteTable("settings", {
  id: integer("id").primaryKey(),
  payload: text("payload").notNull(),
  pinHash: text("pin_hash"),
  pinFailedCount: integer("pin_failed_count").notNull().default(0),
  pinLockedUntil: integer("pin_locked_until", { mode: "timestamp_ms" }),
  updatedAt: integer("updated_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

export const settingsHistory = sqliteTable("settings_history", {
  id: integer("id").primaryKey({ autoIncrement: true }),
  changedAt: integer("changed_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
  actor: text("actor").notNull(),
  reason: text("reason").notNull(),
  doctorConfirmed: integer("doctor_confirmed").notNull().default(0),
  beforePayload: text("before_payload").notNull(),
  afterPayload: text("after_payload").notNull(),
});

export const favorites = sqliteTable("favorites", {
  foodId: text("food_id").primaryKey(),
  createdAt: integer("created_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

export const usualMeals = sqliteTable("usual_meals", {
  id: integer("id").primaryKey({ autoIncrement: true }),
  name: text("name").notNull(),
  items: text("items").notNull(),
  createdAt: integer("created_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

export const educationProgress = sqliteTable("education_progress", {
  cardId: text("card_id").primaryKey(),
  readAt: integer("read_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

/** A family-added food from its package label: total carbohydrate grams for
    a stated amount (e.g. 12 g carbs per 1 glass, 26 g per 40 g pack). */
export const customFoods = sqliteTable("custom_foods", {
  id: integer("id").primaryKey({ autoIncrement: true }),
  clientKey: text("client_key").notNull().unique(),
  name: text("name").notNull(),
  labelCarbsG: real("label_carbs_g").notNull(),
  /** Null = not printed on the label: unknown, never zero. */
  labelFatG: real("label_fat_g"),
  labelProteinG: real("label_protein_g"),
  labelAmount: real("label_amount").notNull(),
  labelUnit: text("label_unit", {
    enum: ["gram", "ml", "piece", "glass", "package", "spoon"],
  }).notNull(),
  /** 1 only when the family explicitly confirmed the label says total carbs 0. */
  zeroConfirmed: integer("zero_confirmed").notNull().default(0),
  createdAt: integer("created_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

export const processedMutations = sqliteTable("processed_mutations", {
  mutationId: text("mutation_id").primaryKey(),
  action: text("action").notNull(),
  resultId: integer("result_id"),
  createdAt: integer("created_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

/** A remembered unknown-carb food: the pack printed no total carbohydrate,
    so it is recorded by name/amount and never counted as zero. Shared
    between the parents' phones and included in the backup. One row per
    exact name so migrating the same phone-local list from two phones
    converges instead of duplicating. */
/** Per-viewer manager-PIN throttling: one viewer guessing the PIN locks
    only that viewer (exponential backoff), never the manager on another
    account/device. viewer_key is a hash of the verified viewer identity,
    never a name or raw id. */
export const pinAttempts = sqliteTable("pin_attempts", {
  viewerKey: text("viewer_key").primaryKey(),
  failedCount: integer("failed_count").notNull().default(0),
  lockCount: integer("lock_count").notNull().default(0),
  lockedUntil: integer("locked_until", { mode: "timestamp_ms" }),
  updatedAt: integer("updated_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});

export const unknownFoods = sqliteTable("unknown_foods", {
  id: integer("id").primaryKey({ autoIncrement: true }),
  clientKey: text("client_key").notNull().unique(),
  name: text("name").notNull().unique(),
  eaten: real("eaten").notNull(),
  unitFa: text("unit_fa").notNull(),
  createdAt: integer("created_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
  updatedAt: integer("updated_at", { mode: "timestamp_ms" }).notNull().$defaultFn(() => new Date()),
});
