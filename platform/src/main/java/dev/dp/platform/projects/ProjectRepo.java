package dev.dp.platform.projects;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ProjectRepo {

    public static final UUID DEFAULT_TEAM = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final UUID DEFAULT_ENVIRONMENT = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private static final RowMapper<Project> PROJECT = (rs, i) -> new Project(
            rs.getObject("id", UUID.class),
            rs.getObject("team_id", UUID.class),
            rs.getString("name"),
            rs.getString("slug"),
            rs.getTimestamp("created_at").toInstant());

    private static final RowMapper<Environment> ENV = (rs, i) -> new Environment(
            rs.getObject("id", UUID.class),
            rs.getObject("project_id", UUID.class),
            rs.getString("name"),
            rs.getString("kind"),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcClient jdbc;

    public ProjectRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Project> list() {
        return jdbc.sql("select * from projects order by created_at").query(PROJECT).list();
    }

    public List<Project> list(UUID teamId) {
        return jdbc.sql("select * from projects where team_id = :t order by created_at")
                .param("t", teamId).query(PROJECT).list();
    }

    public Optional<Project> find(UUID id) {
        return jdbc.sql("select * from projects where id = :id").param("id", id).query(PROJECT).optional();
    }

    public Optional<Project> findBySlug(String slug) {
        return jdbc.sql("select * from projects where slug = :slug").param("slug", slug).query(PROJECT).optional();
    }

    public Project create(String name, String slug) {
        return create(DEFAULT_TEAM, name, slug);
    }

    public Project create(UUID teamId, String name, String slug) {
        return jdbc.sql("insert into projects (id, team_id, name, slug) values (:id, :team, :name, :slug) returning *")
                .param("id", UUID.randomUUID())
                .param("team", teamId)
                .param("name", name)
                .param("slug", slug)
                .query(PROJECT).single();
    }

    public long countForTeam(UUID teamId) {
        return jdbc.sql("select count(*) from projects where team_id = :t").param("t", teamId)
                .query(Long.class).single();
    }

    public void delete(UUID id) {
        jdbc.sql("delete from projects where id = :id").param("id", id).update();
    }

    public List<Environment> listEnvironments(UUID projectId) {
        return jdbc.sql("select * from environments where project_id = :p order by created_at")
                .param("p", projectId).query(ENV).list();
    }

    public Optional<Environment> findEnvironment(UUID id) {
        return jdbc.sql("select * from environments where id = :id").param("id", id).query(ENV).optional();
    }

    public Environment createEnvironment(UUID projectId, String name, String kind) {
        return jdbc.sql("insert into environments (id, project_id, name, kind) values (:id, :p, :name, :kind) returning *")
                .param("id", UUID.randomUUID())
                .param("p", projectId)
                .param("name", name)
                .param("kind", kind)
                .query(ENV).single();
    }
}
