import http from "k6/http";
import { check, sleep } from "k6";
import { BASE_URL, TEST_USER_ID, jsonHeaders } from "./config.js";

export const options = {
  scenarios: {
    publish: {
      executor: "constant-arrival-rate",
      rate: Number(__ENV.RATE || 10),
      timeUnit: "1s",
      duration: __ENV.DURATION || "1m",
      preAllocatedVUs: 20,
      maxVUs: 100,
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.02"],
    http_req_duration: ["p(95)<800", "p(99)<1500"],
  },
};

export default function () {
  const id = `${__VU}-${__ITER}-${Date.now()}`;
  const payload = JSON.stringify({
    title: `压测作品 ${id}`,
    content: `这是一条用于压测作品发布链路的数据，包含 MySQL 事务、Outbox、ES 同步和 Redis 热榜更新。id=${id}`,
    coverUrl: "/api/avatars/lin.svg",
    tags: "压测,SpringBoot,Redis,Kafka",
  });

  const res = http.post(`${BASE_URL}/works`, payload, jsonHeaders(TEST_USER_ID));
  check(res, {
    "publish ok": (r) => r.status === 200 && r.json("code") === 200,
  });

  sleep(0.1);
}

