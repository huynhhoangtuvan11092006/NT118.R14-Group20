import { PrismaClient } from "@prisma/client";
import { env } from "./env.js";

// One client per Node.js process to avoid exhausting PostgreSQL connections.
export const prisma = new PrismaClient({
  log: env.NODE_ENV === "development" ? ["warn", "error"] : ["error"],
});

export async function connectDatabase(): Promise<void> {
  try {
    await prisma.$connect();
    await prisma.$queryRaw`SELECT 1`;
  } catch (error) {
    if (env.NODE_ENV === "development") {
      console.warn("⚠️ WARNING: Database connection failed at 127.0.0.1:5432. Starting server anyway in development mode without DB connection.");
    } else {
      throw error;
    }
  }
}

export async function disconnectDatabase(): Promise<void> {
  try {
    await prisma.$disconnect();
  } catch {
    // Đang tắt server, không cần xử lý thêm
  }
}
