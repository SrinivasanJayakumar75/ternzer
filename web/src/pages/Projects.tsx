import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../App';
import { api, Environment, errMsg, Project as ProjectType, toast } from '../api';
import { Icon } from '../components/Icon';
import { Modal } from '../components/Modal';

type Row = { project: ProjectType; environments: Environment[] };

function created(value: string) {
  return new Intl.DateTimeFormat(undefined, {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  }).format(new Date(value));
}

export default function Projects() {
  const { me, teamId } = useAuth();
  const navigate = useNavigate();
  const [rows, setRows] = useState<Row[]>([]);
  const [loading, setLoading] = useState(true);
  const [showNew, setShowNew] = useState(false);
  const [name, setName] = useState('');
  const [filter, setFilter] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      setRows(await api.projects());
    } catch (e) {
      toast(errMsg(e), 'error');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    setLoading(true);
    void load();
  }, [teamId, load]);

  const team = me?.teams.find((t) => t.team.id === teamId)?.team;
  const environmentCount = rows.reduce((total, row) => total + row.environments.length, 0);
  const planName = team
    ? team.plan === 'expired'
      ? 'No active plan'
      : team.plan.charAt(0).toUpperCase() + team.plan.slice(1)
    : 'No active plan';
  const query = filter.trim().toLowerCase();
  const filteredRows = rows.filter(({ project, environments }) => {
    if (!query) return true;
    return (
      project.name.toLowerCase().includes(query) ||
      project.slug.toLowerCase().includes(query) ||
      environments.some((environment) => environment.name.toLowerCase().includes(query))
    );
  });

  async function create(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    try {
      const createdProject = await api.createProject(name.trim());
      toast(`Project “${createdProject.project.name}” created`);
      setShowNew(false);
      setName('');
      navigate(`/project/${createdProject.project.id}`);
    } catch (err) {
      toast(errMsg(err), 'error');
    } finally {
      setBusy(false);
    }
  }

  function openProject(id: string) {
    navigate(`/project/${id}`);
  }

  return (
    <div className="page aws-page">
      <div className="page-head">
        <div>
          <h1 className="page-title">Projects</h1>
          <div className="page-sub">
            Manage projects, environments, and deployments in this workspace.
          </div>
        </div>
        <div className="page-actions">
          <button
            className="btn"
            onClick={() => {
              setLoading(true);
              void load();
            }}
          >
            Refresh
          </button>
          <button className="btn btn-primary" onClick={() => setShowNew(true)}>
            <Icon name="plus" size={14} />
            Create project
          </button>
        </div>
      </div>

      <div className="aws-summary-grid">
        <div className="aws-summary-card">
          <span>Projects</span>
          <b>{rows.length}</b>
          <em>In this workspace</em>
        </div>
        <div className="aws-summary-card">
          <span>Environments</span>
          <b>{environmentCount}</b>
          <em>Across all projects</em>
        </div>
        <div className="aws-summary-card">
          <span>Current plan</span>
          <b className="aws-summary-text">{planName}</b>
          <em>Hard caps enforced</em>
        </div>
        <div className="aws-summary-card">
          <span>Workspace</span>
          <b className="aws-summary-text">{team?.name ?? '—'}</b>
          <em>{team?.plan === 'expired' ? 'No active plan' : `${planName} plan`}</em>
        </div>
      </div>

      <div className="aws-panel">
        <div className="aws-panel-head">
          <div>
            <h2>Projects</h2>
            <p>Select a project to manage its environments and services.</p>
          </div>
          <div className="aws-panel-tools">
            <label className="aws-filter">
              <Icon name="search" size={13} />
              <input
                value={filter}
                onChange={(e) => setFilter(e.target.value)}
                placeholder="Filter by name or environment"
                aria-label="Filter projects"
              />
            </label>
            <span className="aws-resource-count">
              {filteredRows.length} {filteredRows.length === 1 ? 'resource' : 'resources'}
            </span>
          </div>
        </div>

        {loading ? (
          <div className="aws-loading-rows">
            {[0, 1, 2].map((row) => (
              <div key={row} className="aws-loading-row">
                <span className="skeleton" />
                <span className="skeleton" />
                <span className="skeleton" />
              </div>
            ))}
          </div>
        ) : rows.length === 0 ? (
          <div className="aws-empty">
            <span className="aws-empty-icon">
              <Icon name="grid" size={22} />
            </span>
            <h3>No projects yet</h3>
            <p>Create a project to start deploying services.</p>
            <button className="btn btn-primary" onClick={() => setShowNew(true)}>
              <Icon name="plus" size={14} />
              Create project
            </button>
          </div>
        ) : filteredRows.length === 0 ? (
          <div className="aws-empty aws-empty-compact">
            <h3>No matching projects</h3>
            <p>Try a different project name or environment.</p>
            <button className="btn" onClick={() => setFilter('')}>
              Clear filter
            </button>
          </div>
        ) : (
          <div className="aws-table-wrap">
            <table className="aws-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Environments</th>
                  <th>Created</th>
                  <th aria-label="Actions" />
                </tr>
              </thead>
              <tbody>
                {filteredRows.map(({ project, environments }) => (
                  <tr
                    key={project.id}
                    onClick={() => openProject(project.id)}
                    onKeyDown={(event) => {
                      if (event.key === 'Enter' || event.key === ' ') {
                        event.preventDefault();
                        openProject(project.id);
                      }
                    }}
                    tabIndex={0}
                  >
                    <td>
                      <div className="aws-resource-name">
                        <span className="aws-resource-icon">
                          {project.name.slice(0, 1).toUpperCase()}
                        </span>
                        <span>
                          <b>{project.name}</b>
                          <em>{project.slug}</em>
                        </span>
                      </div>
                    </td>
                    <td>
                      <div className="aws-env-chips">
                        {environments.length === 0 ? (
                          <span className="aws-env-chip aws-env-chip-muted">No environment</span>
                        ) : (
                          environments.map((environment) => (
                            <span key={environment.id} className="aws-env-chip">
                              {environment.name}
                            </span>
                          ))
                        )}
                      </div>
                    </td>
                    <td>{created(project.createdAt)}</td>
                    <td>
                      <button
                        className="aws-row-link"
                        onClick={(event) => {
                          event.stopPropagation();
                          openProject(project.id);
                        }}
                      >
                        Open <span>→</span>
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {showNew && (
        <Modal
          title="New project"
          onClose={() => setShowNew(false)}
          footer={
            <>
              <button className="btn" onClick={() => setShowNew(false)}>
                Cancel
              </button>
              <button className="btn btn-primary" onClick={create} disabled={busy || !name.trim()}>
                {busy ? 'Creating…' : 'Create project'}
              </button>
            </>
          }
        >
          <form onSubmit={create}>
            <div className="field">
              <label htmlFor="pname">Project name</label>
              <input
                id="pname"
                className="input"
                autoFocus
                placeholder="my-app"
                value={name}
                onChange={(e) => setName(e.target.value)}
              />
              <span className="field-hint">A production environment is created for you.</span>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
