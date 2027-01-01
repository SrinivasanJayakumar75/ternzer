-- Custom domains are unlimited on every plan; normalize existing custom plan rows.
update team_custom_plans
set domain_limit = 2147483647
where domain_limit <> 2147483647;
