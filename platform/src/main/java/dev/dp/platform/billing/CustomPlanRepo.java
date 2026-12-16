package dev.dp.platform.billing;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Repository
public class CustomPlanRepo {

    private static final RowMapper<CustomPlan> ROW = (rs, i) -> new CustomPlan(
            rs.getObject("team_id", UUID.class),
            rs.getString("name"),
            rs.getLong("price_minor"),
            rs.getString("currency"),
            rs.getString("billing_interval"),
            rs.getInt("project_limit"),
            rs.getInt("service_limit"),
            rs.getBigDecimal("team_cpu_limit").doubleValue(),
            rs.getInt("team_memory_limit_mb"),
            rs.getBigDecimal("service_cpu_limit").doubleValue(),
            rs.getInt("service_memory_limit_mb"),
            rs.getInt("domain_limit"),
            rs.getString("status"),
            date(rs.getDate("contract_start")),
            date(rs.getDate("contract_end")),
            instant(rs.getTimestamp("next_invoice_at")),
            rs.getString("invoice_note"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    private final JdbcClient jdbc;

    public CustomPlanRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<CustomPlan> find(UUID teamId) {
        return jdbc.sql("select * from team_custom_plans where team_id = :t")
                .param("t", teamId).query(ROW).optional();
    }

    public CustomPlan upsert(CustomPlan plan) {
        jdbc.sql("""
                        insert into team_custom_plans (
                          team_id, name, price_minor, currency, billing_interval,
                          project_limit, service_limit, team_cpu_limit, team_memory_limit_mb,
                          service_cpu_limit, service_memory_limit_mb, domain_limit, status,
                          contract_start, contract_end, next_invoice_at, invoice_note,
                          created_at, updated_at
                        ) values (
                          :team, :name, :price, :currency, :interval,
                          :projects, :services, :teamCpu, :teamMem,
                          :serviceCpu, :serviceMem, :domains, :status,
                          :start, :end, :nextInvoice, :note,
                          now(), now()
                        )
                        on conflict (team_id) do update set
                          name = excluded.name,
                          price_minor = excluded.price_minor,
                          currency = excluded.currency,
                          billing_interval = excluded.billing_interval,
                          project_limit = excluded.project_limit,
                          service_limit = excluded.service_limit,
                          team_cpu_limit = excluded.team_cpu_limit,
                          team_memory_limit_mb = excluded.team_memory_limit_mb,
                          service_cpu_limit = excluded.service_cpu_limit,
                          service_memory_limit_mb = excluded.service_memory_limit_mb,
                          domain_limit = excluded.domain_limit,
                          status = excluded.status,
                          contract_start = excluded.contract_start,
                          contract_end = excluded.contract_end,
                          next_invoice_at = excluded.next_invoice_at,
                          invoice_note = excluded.invoice_note,
                          updated_at = now()
                        """)
                .param("team", plan.teamId())
                .param("name", plan.name())
                .param("price", plan.priceMinor())
                .param("currency", plan.currency())
                .param("interval", plan.billingInterval())
                .param("projects", plan.projectLimit())
                .param("services", plan.serviceLimit())
                .param("teamCpu", plan.teamCpuLimit())
                .param("teamMem", plan.teamMemoryLimitMb())
                .param("serviceCpu", plan.serviceCpuLimit())
                .param("serviceMem", plan.serviceMemoryLimitMb())
                .param("domains", plan.domainLimit())
                .param("status", plan.status())
                .param("start", plan.contractStart() == null ? null : Date.valueOf(plan.contractStart()))
                .param("end", plan.contractEnd() == null ? null : Date.valueOf(plan.contractEnd()))
                .param("nextInvoice", plan.nextInvoiceAt() == null ? null : Timestamp.from(plan.nextInvoiceAt()))
                .param("note", plan.invoiceNote())
                .update();
        return find(plan.teamId()).orElseThrow();
    }

    public void delete(UUID teamId) {
        jdbc.sql("delete from team_custom_plans where team_id = :t").param("t", teamId).update();
    }

    private static LocalDate date(Date value) {
        return value == null ? null : value.toLocalDate();
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
