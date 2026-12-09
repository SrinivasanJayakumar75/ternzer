-- Backfill team ownership for audit events written before tenant stamping existed.
update events e
set team_id = p.team_id
from deployments d
         join services s on s.id = d.service_id
         join environments en on en.id = s.environment_id
         join projects p on p.id = en.project_id
where e.subject_type = 'deployment'
  and e.subject_id = d.id
  and e.team_id is null;
