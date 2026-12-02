ALTER TABLE app_user ADD COLUMN first_name VARCHAR(100);
ALTER TABLE app_user ADD COLUMN last_name VARCHAR(100);

UPDATE app_user AS account
SET first_name = driver.first_name,
    last_name = driver.last_name
FROM driver
WHERE driver.app_user_id = account.id
  AND (account.first_name IS NULL OR account.last_name IS NULL);
