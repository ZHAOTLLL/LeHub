import http from "k6/http";
import { check, sleep } from "k6";
import { BASE_URL, HOT_WORK_ID, SEARCH_KEYWORD, defaultHeaders } from "./config.js";

export const options = {
  scenarios: {
    warmup: {
      executor: "constant-vus",
      vus: 5,
      duration: "20s",
      tags: { phase: "warmup" },
    },
    read_mixed: {
      executor: "ramping-vus",
      startVUs: 10,
      stages: [
        { duration: "30s", target: 30 },
        { duration: "1m", target: 80 },
        { duration: "30s", target: 120 },
        { duration: "30s", target: 0 },
      ],
      tags: { phase: "load" },
      startTime: "20s",
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<500", "p(99)<1000"],
  },
};

export default function () {
  const group = Math.random();
  let res;

  if (group < 0.35) {
    res = http.get(`${BASE_URL}/works?page=1&size=20`, defaultHeaders());
    check(res, { "list ok": (r) => r.status === 200 });
  } else if (group < 0.6) {
    res = http.get(`${BASE_URL}/works?keyword=${encodeURIComponent(SEARCH_KEYWORD)}&page=1&size=20`, defaultHeaders());
    check(res, { "search ok": (r) => r.status === 200 });
  } else if (group < 0.85) {
    res = http.get(`${BASE_URL}/works/${HOT_WORK_ID}`, defaultHeaders());
    check(res, { "detail ok": (r) => r.status === 200 });
  } else {
    res = http.get(`${BASE_URL}/works/hot`, defaultHeaders());
    check(res, { "hot ok": (r) => r.status === 200 });
  }

  sleep(Math.random() * 0.5);
}

