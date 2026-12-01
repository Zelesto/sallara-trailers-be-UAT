INSERT INTO role (name, description)
SELECT 'DRIVER', 'Driver mobile app access'
WHERE NOT EXISTS (SELECT 1 FROM role WHERE name = 'DRIVER');

DELETE FROM user_role existing_role
USING driver d, role dispatcher_role
WHERE d.app_user_id = existing_role.user_id
  AND existing_role.role_id = dispatcher_role.id
  AND dispatcher_role.name = 'DISPATCHER'
  AND NOT EXISTS (
      SELECT 1
      FROM user_role other_role
      WHERE other_role.user_id = existing_role.user_id
        AND other_role.role_id <> dispatcher_role.id
  );

INSERT INTO user_role (user_id, role_id)
SELECT DISTINCT d.app_user_id, driver_role.id
FROM driver d
JOIN role driver_role ON driver_role.name = 'DRIVER'
WHERE d.app_user_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM user_role existing_role
      WHERE existing_role.user_id = d.app_user_id
        AND existing_role.role_id = driver_role.id
  );
