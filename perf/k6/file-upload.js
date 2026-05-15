import http from "k6/http";
import { check, sleep } from "k6";
import { BASE_URL, defaultHeaders } from "./config.js";

export const options = {
  scenarios: {
    upload_small_files: {
      executor: "constant-arrival-rate",
      rate: Number(__ENV.RATE || 5),
      timeUnit: "1s",
      duration: __ENV.DURATION || "1m",
      preAllocatedVUs: 10,
      maxVUs: 50,
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.03"],
    http_req_duration: ["p(95)<1200", "p(99)<2500"],
  },
};

export default function () {
  const content = `vibe-coding upload perf ${__VU}-${__ITER}-${Date.now()}\n`;
  const payload = {
    file: http.file(content, `perf-${__VU}-${__ITER}.txt`, "text/plain"),
  };

  const res = http.post(`${BASE_URL}/files/upload`, payload, defaultHeaders());
  check(res, {
    "upload ok": (r) => r.status === 200 && r.json("code") === 200,
  });

  sleep(0.2);
}

