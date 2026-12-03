import { loadEnvFile } from "node:process";
import { fileURLToPath } from "node:url";

export function loadServerEnv(path = fileURLToPath(new URL("../.env", import.meta.url))) {
  try {
    // Node preserves variables already supplied by the terminal.
    loadEnvFile(path);
  } catch (error) {
    if (error.code !== "ENOENT") throw error;
  }

  if (!process.env.MONGODB_URI && process.env.MONGO_URI) {
    process.env.MONGODB_URI = process.env.MONGO_URI;
  }
  if (!process.env.SPRING_DATA_MONGODB_DATABASE && process.env.MONGO_DB_NAME) {
    process.env.SPRING_DATA_MONGODB_DATABASE = process.env.MONGO_DB_NAME;
  }
}
