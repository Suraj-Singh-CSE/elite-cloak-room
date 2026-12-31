// Checks the running PostgreSQL and Redis of compose.yaml: npm run services:check
// Needs only Node.js and Docker, on every operating system. Ends with 1 if a check fails.
import { spawnSync } from "node:child_process";
import { connect } from "node:net";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("..", import.meta.url));

function compose(...args) {
  const result = spawnSync("docker", ["compose", ...args], {
    cwd: root,
    encoding: "utf8",
    timeout: 30_000,
  });
  if (result.error) throw result.error;
  return {
    ok: result.status === 0,
    output: `${result.stdout}${result.stderr}`.trim(),
  };
}

// The password stays inside the container: the shell there reads it from its own environment.
function psql(password, sql) {
  const command = `${password} psql -w -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "${sql}"`;
  return compose("exec", "-T", "postgres", "sh", "-c", command);
}

// Sends bytes to the published port, as a program on this computer would, and returns the answer.
function ask(service, containerPort, bytes) {
  const { ok, output } = compose("port", service, containerPort);
  const port = /^127\.0\.0\.1:(\d+)$/.exec(output)?.[1];
  if (!ok || !port) {
    throw new Error(`expected a port on 127.0.0.1 only, got: ${output}`);
  }
  return new Promise((resolve, reject) => {
    const socket = connect(Number(port), "127.0.0.1", () =>
      socket.write(bytes),
    );
    socket.setTimeout(5_000, () => socket.destroy(new Error("no answer")));
    socket.once("error", reject);
    socket.once("close", () => reject(new Error("closed without an answer")));
    socket.once("data", (data) => {
      resolve(data.toString("latin1").trim());
      socket.destroy();
    });
  });
}

function expect(passed, output) {
  if (!passed) throw new Error(`unexpected answer: ${output}`);
  return output;
}

const checks = {
  "PostgreSQL answers with the password": () => {
    const { ok, output } = psql(
      'PGPASSWORD="$POSTGRES_PASSWORD"',
      "select version()",
    );
    return expect(ok && output.startsWith("PostgreSQL "), output);
  },
  "PostgreSQL uses UTF-8, UTC and SCRAM": () => {
    const { ok, output } = psql(
      'PGPASSWORD="$POSTGRES_PASSWORD"',
      "select concat_ws(' ', current_setting('server_encoding'), current_setting('TimeZone'), current_setting('password_encryption'))",
    );
    return expect(ok && output === "UTF8 UTC scram-sha-256", output);
  },
  "PostgreSQL refuses a wrong password": () => {
    const { ok, output } = psql("PGPASSWORD=wrong", "select 1");
    expect(!ok && output.includes("password authentication failed"), output);
  },
  "PostgreSQL refuses no password": () => {
    const { ok, output } = psql("env -u PGPASSWORD", "select 1");
    expect(!ok && output.includes("no password supplied"), output);
  },
  "PostgreSQL can be reached from this computer": async () => {
    // "Do you support TLS?" S is yes, N is no. Only PostgreSQL answers like this.
    const question = Buffer.from([0, 0, 0, 8, 4, 210, 22, 47]);
    const answer = await ask("postgres", "5432", question);
    expect(/^[SN]$/.test(answer), answer);
  },
  "Redis answers with the password": () => {
    const { output } = compose("exec", "-T", "redis", "redis-cli", "ping");
    return expect(output === "PONG", output);
  },
  "Redis refuses a wrong password": async () => {
    const answer = await ask("redis", "6379", "AUTH wrong\r\n");
    expect(answer.startsWith("-WRONGPASS"), answer);
  },
  "Redis refuses no password": async () => {
    const answer = await ask("redis", "6379", "PING\r\n");
    expect(answer.startsWith("-NOAUTH"), answer);
  },
};

for (const [name, check] of Object.entries(checks)) {
  try {
    const detail = await check();
    console.log(`ok    ${name}${detail ? `: ${detail}` : ""}`);
  } catch (error) {
    process.exitCode = 1;
    console.error(`FAIL  ${name}: ${error.message}`);
  }
}
