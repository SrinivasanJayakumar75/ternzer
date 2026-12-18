-- Remove the public Free plan. Existing free workspaces become expired:
-- data is preserved, services stop, and a subscription/custom plan resumes them.
alter table teams alter column plan set default 'expired';

update teams
set plan = 'expired',
    suspended_at = coalesce(suspended_at, now())
where plan = 'free';
