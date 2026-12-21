package br.com.teraploy.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "teraploy.worker.enabled", havingValue = "true")
class WorkerSchedule {
    private final DeploymentWorker worker;
    private final RuntimeAdapter adapter;

    WorkerSchedule(DeploymentWorker worker, RuntimeAdapter adapter) {
        this.worker = worker;
        this.adapter = adapter;
    }

    @Scheduled(fixedDelay = 1000)
    void tick() {
        worker.tick(adapter);
    }
}

@Component
class ExpirationCleanup {
    private final Db db;

    ExpirationCleanup(Db db) {
        this.db = db;
    }

    @org.springframework.beans.factory.annotation.Value("${AUDIT_RETENTION_DAYS:0}")
    private int retention;

    @Scheduled(initialDelay = 900000, fixedDelay = 900000)
    void clean() {
        if (retention >= 30) purge(retention);
        db.update("delete from github_flow where expires_at<now()");
        db.update("delete from session where expires_at<now()");
        db.update("delete from challenge where expires_at<now()");
        db.update("delete from password_reset where expires_at<now()");
        db.update("delete from rate_bucket where expires_at<now()");
    }

    int purge(int days) {
        if (days < 30) throw new IllegalArgumentException("Prazo mínimo de 30 dias");
        return db.write(
                () -> {
                    db.one(
                            "select set_config('teraploy.audit_retention_days', ?, true)",
                            Integer.toString(days));
                    return db.update(
                            """
delete from audit_event where id in (
  select id from audit_event e where created_at < now() - ? * interval '1 day'
  and not exists(select 1 from operation where id in (e.target_id,e.request_id)
    and (active or status in ('QUEUED','RUNNING','RECONCILING')))
  order by created_at limit 1000)
""",
                            days);
                });
    }
}
