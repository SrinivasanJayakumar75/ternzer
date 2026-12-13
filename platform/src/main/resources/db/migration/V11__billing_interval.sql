-- Billing interval for the active Polar subscription: monthly or yearly.
alter table team_billing
    add column if not exists billing_interval text not null default 'month';

alter table team_billing
    drop constraint if exists team_billing_interval_check;

alter table team_billing
    add constraint team_billing_interval_check
    check (billing_interval in ('month', 'year'));
