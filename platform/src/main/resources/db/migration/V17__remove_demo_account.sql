-- Remove the legacy public demo login from existing installs. The seeded demo
-- workspace is not deleted automatically here because operators may want to
-- clean up its containers through the console; removing the user revokes access.
delete from users where lower(email) = 'demo@dp.dev';
