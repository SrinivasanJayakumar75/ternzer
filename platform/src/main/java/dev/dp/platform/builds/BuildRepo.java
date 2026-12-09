package dev.dp.platform.builds;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class BuildRepo {

    private final JdbcClient jdbc;

    public BuildRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID start(UUID serviceId, UUID deploymentId, String logPath) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into builds (id, service_id, deployment_id, status, log_path, started_at)
                        values (:id, :s, :d, 'RUNNING', :log, now())
                        """)
                .param("id", id)
                .param("s", serviceId)
                .param("d", deploymentId)
                .param("log", logPath)
                .update();
        return id;
    }

    public void finish(UUID id, String status, String imageRef) {
        jdbc.sql("update builds set status = :st, image_ref = :img, finished_at = now() where id = :id")
                .param("st", status).param("img", imageRef).param("id", id).update();
    }
}
