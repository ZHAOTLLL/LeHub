-- Optional seed users for token seckill pressure tests.
-- Run this only in a local/dev database.
-- The password hash is not important for k6 because current perf scripts pass userId header directly.

INSERT INTO user
(id, username, nickname, password, avatar, bio, email, follow_count, fans_count, work_count, status, create_by, create_time, update_by, update_time, deleted)
SELECT seq.id,
       CONCAT('perf_user_', seq.id),
       CONCAT('PerfUser', seq.id),
       '$2a$10$iEtsc58I8cv3hZxnoBTOMeWZOsFdpyHpT49VJmsEqxtdiH515UbaK',
       '/api/avatars/lin.svg',
       'pressure test user',
       CONCAT('perf_user_', seq.id, '@local.dev'),
       0,
       0,
       0,
       0,
       1,
       NOW(),
       1,
       NOW(),
       0
FROM (
  SELECT 10000 + ones.n + tens.n * 10 + hundreds.n * 100 AS id
  FROM
    (SELECT 0 n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) ones,
    (SELECT 0 n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) tens,
    (SELECT 0 n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) hundreds
) seq
WHERE seq.id < 11000
ON DUPLICATE KEY UPDATE update_time = NOW();

INSERT INTO user_role
(user_id, role_code, create_by, create_time, update_by, update_time, deleted)
SELECT id, 'USER', 1, NOW(), 1, NOW(), 0
FROM user
WHERE id >= 10000 AND id < 11000
ON DUPLICATE KEY UPDATE update_time = NOW();

