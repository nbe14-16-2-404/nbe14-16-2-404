#!/usr/bin/env node
// Claude 가 이 프로그램을 켜고 표준 입출력으로 이야기한다. 그래서 console.log 를 쓰면 안 된다.
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";

import { Platform } from "./platform.js";
import { createServer } from "./server.js";

const {
  PLATFORM_API_URL = "http://localhost:8080",
  PLATFORM_WEB_URL = "http://localhost:3000",
  PLATFORM_USERNAME,
  PLATFORM_PASSWORD,
} = process.env;

try {
  const platform = new Platform({
    apiUrl: PLATFORM_API_URL,
    username: PLATFORM_USERNAME,
    password: PLATFORM_PASSWORD,
  });
  await createServer(platform, { webUrl: PLATFORM_WEB_URL }).connect(
    new StdioServerTransport(),
  );
} catch (e) {
  console.error(e.message);
  process.exit(1);
}
