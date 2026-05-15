import http from "k6/http";
import { check, sleep } from "k6";
import { BASE_URL, defaultHeaders } from "./config.js";

export const options = {
  scenarios: {
    claim_spike: {
      executor: "ramping-vus",
      startVUs: 1,
      stages: [
        { duration: "10s", target: 50 },
        { duration: "20s", target: 200 },
        { duration: "20s", target: 200 },
        { duration: "10s", target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_duration: ["p(95)<700", "p(99)<1500"],
  },
};

export function setup() {
  const current = http.get(`${BASE_URL}/token-events/current`, defaultHeaders());
  const eventId = __ENV.TOKEN_EVENT_ID || current.json("data.id");
  return { eventId };
}

export default function (data) {
  const userId = Number(__ENV.USER_BASE_ID || 10000) + __VU;
  const res = http.post(`${BASE_URL}/token-events/${data.eventId}/claim`, null, defaultHeaders(userId));

  check(res, {
    "claim handled": (r) => [200, 400, 500].includes(r.status),
    "no raw server error page": (r) => !String(r.body).includes("<html"),
  });

  sleep(Math.random() * 0.2);
}

