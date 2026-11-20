package com.marketscout.persistence;

import com.marketscout.alert.AlertChannel;
import com.marketscout.alert.AlertChannelRepository;
import com.marketscout.alert.AlertDelivery;
import com.marketscout.alert.AlertDeliveryRepository;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.common.audit.AuditLog;
import com.marketscout.common.audit.AuditLogRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.*;
import com.marketscout.dashboard.PricePoint;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class SchemaAndConstraintsIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("marketscout_test")
            .withUsername("marketscout")
            .withPassword("secret");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CompetitorRepository competitorRepository;
    @Autowired private MonitoredUrlRepository monitoredUrlRepository;
    @Autowired private CrawlSnapshotRepository crawlSnapshotRepository;
    @Autowired private PricePointRepository pricePointRepository;
    @Autowired private ChangeEventRepository changeEventRepository;
    @Autowired private CrawlJobRepository crawlJobRepository;
    @Autowired private UsageDailyRepository usageDailyRepository;
    @Autowired private AlertChannelRepository alertChannelRepository;
    @Autowired private AlertDeliveryRepository alertDeliveryRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void flywayMigrationAndHibernateValidation_passes() {
        Workspace ws = new Workspace("Acme Workspace", false);
        ws = workspaceRepository.save(ws);
        assertThat(ws.getId()).isNotNull();

        assertThat(workspaceRepository.findById(ws.getId())).isPresent();
    }

    @Test
    void checkConstraints_rejectBadEnumValues() {
        Workspace ws = workspaceRepository.save(new Workspace("Check Constraint Workspace", false));

        // 1. Invalid User role (must be ADMIN or VIEWER)
        User invalidUser = new User();
        invalidUser.setWorkspaceId(ws.getId());
        invalidUser.setEmail("test@invalidrole.com");
        invalidUser.setPasswordHash("hash123");
        invalidUser.setFullName("Test User");
        invalidUser.setRole("SUPERADMIN");

        assertThatThrownBy(() -> userRepository.saveAndFlush(invalidUser))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 2. Invalid CrawlJob status (must be QUEUED, RUNNING, DONE, FAILED)
        Competitor comp = new Competitor();
        comp.setWorkspaceId(ws.getId());
        comp.setName("Comp A");
        comp.setDomain("compa.com");
        comp = competitorRepository.save(comp);

        MonitoredUrl url = new MonitoredUrl();
        url.setWorkspaceId(ws.getId());
        url.setCompetitorId(comp.getId());
        url.setUrl("https://compa.com/pricing");
        url.setScanFrequency("DAILY");
        url = monitoredUrlRepository.save(url);

        CrawlJob invalidJob = new CrawlJob();
        invalidJob.setWorkspaceId(ws.getId());
        invalidJob.setMonitoredUrlId(url.getId());
        invalidJob.setKind("SCHEDULED");
        invalidJob.setStatus("PENDING"); // Invalid! Must be QUEUED, RUNNING, DONE, or FAILED

        CrawlJob finalInvalidJob = invalidJob;
        assertThatThrownBy(() -> crawlJobRepository.saveAndFlush(finalInvalidJob))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 3. Invalid ChangeEvent severity (must be HIGH, MEDIUM, LOW)
        CrawlSnapshot snap = new CrawlSnapshot();
        snap.setWorkspaceId(ws.getId());
        snap.setMonitoredUrlId(url.getId());
        snap.setContentHash("abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890");
        snap.setExtractedData("{}");
        snap.setExtractionMethod("LLM");
        snap = crawlSnapshotRepository.save(snap);

        ChangeEvent invalidEvent = new ChangeEvent();
        invalidEvent.setWorkspaceId(ws.getId());
        invalidEvent.setMonitoredUrlId(url.getId());
        invalidEvent.setCurrentSnapshotId(snap.getId());
        invalidEvent.setSeverity("CRITICAL"); // Invalid! Must be HIGH, MEDIUM, or LOW
        invalidEvent.setState("CONFIRMED");
        invalidEvent.setSummaryText("Test");
        invalidEvent.setDiffPayload("{}");

        ChangeEvent finalInvalidEvent = invalidEvent;
        assertThatThrownBy(() -> changeEventRepository.saveAndFlush(finalInvalidEvent))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void partialUniqueIndex_enforcesSingleActiveJobPerUrl() {
        Workspace ws = workspaceRepository.save(new Workspace("Job Unique Workspace", false));

        Competitor comp = new Competitor();
        comp.setWorkspaceId(ws.getId());
        comp.setName("Unique Comp");
        comp.setDomain("uniquecomp.com");
        comp = competitorRepository.save(comp);

        MonitoredUrl url = new MonitoredUrl();
        url.setWorkspaceId(ws.getId());
        url.setCompetitorId(comp.getId());
        url.setUrl("https://uniquecomp.com/pricing");
        url.setScanFrequency("DAILY");
        url = monitoredUrlRepository.save(url);

        // 1. First active job: QUEUED
        CrawlJob job1 = new CrawlJob();
        job1.setWorkspaceId(ws.getId());
        job1.setMonitoredUrlId(url.getId());
        job1.setKind("SCHEDULED");
        job1.setStatus("QUEUED");
        job1 = crawlJobRepository.saveAndFlush(job1);
        assertThat(job1.getId()).isNotNull();

        // 2. Second active job for same URL: RUNNING -> must be rejected by uq_jobs_one_active_per_url
        CrawlJob job2 = new CrawlJob();
        job2.setWorkspaceId(ws.getId());
        job2.setMonitoredUrlId(url.getId());
        job2.setKind("MANUAL");
        job2.setStatus("RUNNING");

        assertThatThrownBy(() -> crawlJobRepository.saveAndFlush(job2))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 3. Complete job1 by setting status to DONE
        job1.setStatus("DONE");
        job1.setFinishedAt(Instant.now());
        crawlJobRepository.saveAndFlush(job1);

        // 4. Now a new active job for that URL must succeed
        CrawlJob job3 = new CrawlJob();
        job3.setWorkspaceId(ws.getId());
        job3.setMonitoredUrlId(url.getId());
        job3.setKind("CONFIRMATION");
        job3.setStatus("QUEUED");
        job3 = crawlJobRepository.saveAndFlush(job3);
        assertThat(job3.getId()).isNotNull();
    }

    @Test
    void deletingWorkspace_cascadesEverywhere() {
        // 1. Create a workspace with a full hierarchy of records
        Workspace ws = workspaceRepository.save(new Workspace("Cascade Workspace", false));
        UUID wsId = ws.getId();

        User user = new User();
        user.setWorkspaceId(wsId);
        user.setEmail("cascade@test.com");
        user.setPasswordHash("pass");
        user.setFullName("Cascade User");
        user.setRole("ADMIN");
        user = userRepository.save(user);

        Competitor comp = new Competitor();
        comp.setWorkspaceId(wsId);
        comp.setName("Cascade Comp");
        comp.setDomain("cascade.com");
        comp = competitorRepository.save(comp);

        MonitoredUrl url = new MonitoredUrl();
        url.setWorkspaceId(wsId);
        url.setCompetitorId(comp.getId());
        url.setUrl("https://cascade.com/pricing");
        url.setScanFrequency("DAILY");
        url = monitoredUrlRepository.save(url);

        CrawlSnapshot snap = new CrawlSnapshot();
        snap.setWorkspaceId(wsId);
        snap.setMonitoredUrlId(url.getId());
        snap.setContentHash("1111222233334444555566667777888811112222333344445555666677778888");
        snap.setExtractedData("{}");
        snap.setExtractionMethod("LLM");
        snap = crawlSnapshotRepository.save(snap);

        PricePoint pp = new PricePoint();
        pp.setWorkspaceId(wsId);
        pp.setMonitoredUrlId(url.getId());
        pp.setSnapshotId(snap.getId());
        pp.setTierKey("pro");
        pp.setTierName("Pro");
        pp.setTierRank((short) 1);
        pp.setMonthlyPrice(new BigDecimal("49.0000"));
        pp.setPricingModel("FLAT");
        pricePointRepository.save(pp);

        ChangeEvent event = new ChangeEvent();
        event.setWorkspaceId(wsId);
        event.setMonitoredUrlId(url.getId());
        event.setCurrentSnapshotId(snap.getId());
        event.setSeverity("HIGH");
        event.setState("CONFIRMED");
        event.setSummaryText("Price change");
        event.setDiffPayload("{}");
        event = changeEventRepository.save(event);

        CrawlJob job = new CrawlJob();
        job.setWorkspaceId(wsId);
        job.setMonitoredUrlId(url.getId());
        job.setKind("SCHEDULED");
        job.setStatus("QUEUED");
        crawlJobRepository.save(job);

        UsageDaily usage = new UsageDaily(new UsageDailyId(wsId, LocalDate.now()));
        usage.setScans(1);
        usageDailyRepository.save(usage);

        AlertChannel channel = new AlertChannel();
        channel.setWorkspaceId(wsId);
        channel.setType("SLACK");
        channel.setLabel("Alerts");
        channel.setWebhookUrlEnc(new byte[]{1, 2, 3});
        channel.setWebhookHost("hooks.slack.com");
        channel = alertChannelRepository.save(channel);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(event.getId());
        delivery.setChannelId(channel.getId());
        delivery.setStatus("PENDING");
        alertDeliveryRepository.save(delivery);

        AuditLog log = new AuditLog();
        log.setWorkspaceId(wsId);
        log.setAction("WORKSPACE_CREATED");
        auditLogRepository.save(log);

        // Verify rows exist before deletion
        assertThat(userRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(competitorRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(monitoredUrlRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(crawlSnapshotRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(pricePointRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(changeEventRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(crawlJobRepository.findAllByWorkspaceId(wsId)).hasSize(1);
        assertThat(usageDailyRepository.findAllByIdWorkspaceId(wsId)).hasSize(1);
        assertThat(alertChannelRepository.findAllByWorkspaceId(wsId)).hasSize(1);

        // 2. Delete workspace via cascade
        jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", wsId);

        // 3. Verify zero orphan rows in any dependent table
        assertThat(userRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(competitorRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(monitoredUrlRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(crawlSnapshotRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(pricePointRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(changeEventRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(crawlJobRepository.findAllByWorkspaceId(wsId)).isEmpty();
        assertThat(usageDailyRepository.findAllByIdWorkspaceId(wsId)).isEmpty();
        assertThat(alertChannelRepository.findAllByWorkspaceId(wsId)).isEmpty();
    }
}
