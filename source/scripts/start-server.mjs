import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { loadServerEnv } from "./server-env.mjs";

loadServerEnv();

// Use the Windows certificate store unless a Java trust store was explicitly configured.
const javaOptions = `${process.env.JAVA_TOOL_OPTIONS || ""} ${process.env.JDK_JAVA_OPTIONS || ""}`;
if (process.platform === "win32" && !javaOptions.includes("-Djavax.net.ssl.trustStore")) {
  process.env.JAVA_TOOL_OPTIONS = `${process.env.JAVA_TOOL_OPTIONS || ""} -Djavax.net.ssl.trustStoreType=Windows-ROOT`.trim();
}

const server = spawn("mvn", ["-f", "server/pom.xml", "spring-boot:run"], {
  cwd: fileURLToPath(new URL("../", import.meta.url)),
  stdio: "inherit",
  shell: process.platform === "win32",
});

server.on("error", (error) => {
  console.error("Không khởi động được Maven:", error.message);
  process.exitCode = 1;
});
server.on("exit", (code) => {
  process.exitCode = code ?? 1;
});
