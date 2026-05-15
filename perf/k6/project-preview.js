import http from "k6/http";
import { check, sleep } from "k6";
import { BASE_URL, HOT_WORK_ID, defaultHeaders } from "./config.js";

export const options = {
  scenarios: {
    preview: {
      executor: "constant-vus",
      vus: Number(__ENV.VUS || 30),
      duration: __ENV.DURATION || "1m",
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<500", "p(99)<1000"],
  },
};

export default function () {
  const res = http.get(`${BASE_URL}/works/${HOT_WORK_ID}/preview`, defaultHeaders());
  check(res, {
    "preview ok": (r) => r.status === 200 && r.json("data.previewUrl"),
  });
  sleep(Math.random() * 0.5);
}

