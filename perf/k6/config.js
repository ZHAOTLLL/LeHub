export const BASE_URL = __ENV.BASE_URL || "http://127.0.0.1:8080/api";
export const TEST_USER_ID = __ENV.TEST_USER_ID || "1";
export const HOT_WORK_ID = __ENV.HOT_WORK_ID || "10101";
export const SEARCH_KEYWORD = __ENV.SEARCH_KEYWORD || "Redis";
export const TOKEN_EVENT_ID = __ENV.TOKEN_EVENT_ID || "";

export function jsonHeaders(userId = TEST_USER_ID) {
  return {
    headers: {
      "Content-Type": "application/json",
      "userId": String(userId),
    },
  };
}

export function defaultHeaders(userId = TEST_USER_ID) {
  return {
    headers: {
      "userId": String(userId),
    },
  };
}

