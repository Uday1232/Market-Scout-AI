package com.marketscout.dashboard;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.TenantIsolationTestSupport;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(Phase8QueryCountIntegrationTest.QueryCountConfig.class)
class Phase8QueryCountIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private TenantIsolationTestSupport tenantSupport;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private PricePointRepository pricePointRepository;

    @Autowired
    private CrawlSnapshotRepository crawlSnapshotRepository;

    @Autowired
    private ChangeEventRepository changeEventRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private SessionRepository sessionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private TenantIsolationTestSupport.TenantContext context;
    private Cookie viewerCookieA;

    public static class QueryCounter {
        private static final ThreadLocal<AtomicInteger> COUNTER = new ThreadLocal<>();

        public static void start() {
            COUNTER.set(new AtomicInteger(0));
        }

        public static int stop() {
            AtomicInteger c = COUNTER.get();
            COUNTER.remove();
            return c != null ? c.get() : 0;
        }

        public static void increment() {
            AtomicInteger c = COUNTER.get();
            if (c != null) {
                c.incrementAndGet();
            }
        }
    }

    @TestConfiguration
    static class QueryCountConfig {
        @Bean
        static BeanPostProcessor dataSourceProxyPostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof DataSource ds && !Proxy.isProxyClass(bean.getClass())) {
                        return wrapDataSource(ds);
                    }
                    return bean;
                }
            };
        }

        private static DataSource wrapDataSource(DataSource target) {
            return (DataSource) Proxy.newProxyInstance(
                    target.getClass().getClassLoader(),
                    new Class<?>[]{DataSource.class},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                            if ("getConnection".equals(method.getName())) {
                                Connection conn = (Connection) method.invoke(target, args);
                                return wrapConnection(conn);
                            }
                            if ("unwrap".equals(method.getName()) && args != null && args.length == 1) {
                                Class<?> iface = (Class<?>) args[0];
                                if (iface.isInstance(target)) return target;
                            }
                            if ("isWrapperFor".equals(method.getName()) && args != null && args.length == 1) {
                                Class<?> iface = (Class<?>) args[0];
                                if (iface.isInstance(target)) return true;
                            }
                            return method.invoke(target, args);
                        }
                    }
            );
        }

        private static Connection wrapConnection(Connection targetConn) {
            return (Connection) Proxy.newProxyInstance(
                    targetConn.getClass().getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if (name.startsWith("prepareStatement") || name.startsWith("createStatement") || name.startsWith("prepareCall")) {
                            QueryCounter.increment();
                        }
                        return method.invoke(targetConn, args);
                    }
            );
        }
    }

    @BeforeEach
    void setUp() {
        changeEventRepository.deleteAll();
        pricePointRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        sessionRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        context = tenantSupport.setupTwoWorkspaces();
        String tokenViewerA = sessionService.createSession(context.viewerA().getId(), "127.0.0.1", "Agent");
        viewerCookieA = new Cookie("ms_session", tokenViewerA);
    }

    @Test
    @DisplayName("GET /competitors executes identical number of queries with 5 vs 500 rows (Rule A9: Zero N+1)")
    void queryCountCompetitors() throws Exception {
        UUID wsId = context.workspaceA().getId();

        // 1. Populate 5 competitors with URLs
        populateCompetitors(wsId, 5);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/competitors").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count5 = QueryCounter.stop();

        // 2. Clear and populate 500 competitors with URLs
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        populateCompetitors(wsId, 500);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/competitors").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count500 = QueryCounter.stop();

        assertThat(count5).isGreaterThan(0);
        assertThat(count500).as("Query count with 500 rows must equal query count with 5 rows").isEqualTo(count5);
    }

    @Test
    @DisplayName("GET /dashboard/summary executes identical number of queries with 5 vs 500 rows (Rule A9: Zero N+1)")
    void queryCountSummary() throws Exception {
        UUID wsId = context.workspaceA().getId();

        // 1. Populate 5 items
        populatePricingData(wsId, 5);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/dashboard/summary").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count5 = QueryCounter.stop();

        // 2. Clear and populate 500 items
        changeEventRepository.deleteAll();
        pricePointRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        populatePricingData(wsId, 500);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/dashboard/summary").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count500 = QueryCounter.stop();

        assertThat(count5).isGreaterThan(0);
        assertThat(count500).as("Query count with 500 rows must equal query count with 5 rows").isEqualTo(count5);
    }

    @Test
    @DisplayName("GET /dashboard/pricing-matrix executes identical number of queries with 5 vs 500 rows (Rule A9: Zero N+1)")
    void queryCountPricingMatrix() throws Exception {
        UUID wsId = context.workspaceA().getId();

        // 1. Populate 5 competitors with baselines and price points
        populatePricingData(wsId, 5);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/dashboard/pricing-matrix").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count5 = QueryCounter.stop();

        // 2. Clear and populate 500 items
        changeEventRepository.deleteAll();
        pricePointRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        populatePricingData(wsId, 500);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/dashboard/pricing-matrix").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count500 = QueryCounter.stop();

        assertThat(count5).isGreaterThan(0);
        assertThat(count500).as("Query count with 500 rows must equal query count with 5 rows").isEqualTo(count5);
    }

    @Test
    @DisplayName("GET /dashboard/price-trends executes identical number of queries with 5 vs 500 rows (Rule A9: Zero N+1)")
    void queryCountPriceTrends() throws Exception {
        UUID wsId = context.workspaceA().getId();

        // 1. Populate 5 items
        populatePricingData(wsId, 5);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/dashboard/price-trends?rank=ENTRY&months=6").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count5 = QueryCounter.stop();

        // 2. Clear and populate 500 items
        changeEventRepository.deleteAll();
        pricePointRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        populatePricingData(wsId, 500);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/dashboard/price-trends?rank=ENTRY&months=6").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count500 = QueryCounter.stop();

        assertThat(count5).isGreaterThan(0);
        assertThat(count500).as("Query count with 500 rows must equal query count with 5 rows").isEqualTo(count5);
    }

    @Test
    @DisplayName("GET /change-events executes identical number of queries with 5 vs 500 rows (Rule A9: Zero N+1)")
    void queryCountChangeEvents() throws Exception {
        UUID wsId = context.workspaceA().getId();

        // 1. Populate 5 change events
        populateChangeEvents(wsId, 5);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/change-events").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count5 = QueryCounter.stop();

        // 2. Clear and populate 500 change events
        changeEventRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        populateChangeEvents(wsId, 500);

        QueryCounter.start();
        mockMvc.perform(get("/api/v1/change-events").cookie(viewerCookieA))
                .andExpect(status().isOk());
        int count500 = QueryCounter.stop();

        assertThat(count5).isGreaterThan(0);
        assertThat(count500).as("Query count with 500 rows must equal query count with 5 rows").isEqualTo(count5);
    }

    private void populateCompetitors(UUID wsId, int count) {
        List<Object[]> compParams = new ArrayList<>(count);
        List<Object[]> urlParams = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            UUID compId = UUID.randomUUID();
            compParams.add(new Object[]{compId, wsId, "Comp " + i, "comp" + i + ".com"});
            urlParams.add(new Object[]{UUID.randomUUID(), compId, wsId, "https://comp" + i + ".com/pricing", "PRICING", "DAILY", true, "SUCCESS"});
        }

        jdbcTemplate.batchUpdate(
                "INSERT INTO competitors (id, workspace_id, name, domain) VALUES (?, ?, ?, ?)",
                compParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO monitored_urls (id, competitor_id, workspace_id, url, page_type, scan_frequency, is_active, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                urlParams
        );
    }

    private void populatePricingData(UUID wsId, int count) {
        List<Object[]> compParams = new ArrayList<>(count);
        List<Object[]> urlParams = new ArrayList<>(count);
        List<Object[]> snapParams = new ArrayList<>(count);
        List<Object[]> updateUrlParams = new ArrayList<>(count);
        List<Object[]> ppParams = new ArrayList<>(count);

        Instant now = Instant.now();
        for (int i = 0; i < count; i++) {
            UUID compId = UUID.randomUUID();
            UUID urlId = UUID.randomUUID();
            UUID snapId = UUID.randomUUID();

            compParams.add(new Object[]{compId, wsId, "Comp " + i, "comp" + i + ".com"});
            urlParams.add(new Object[]{urlId, compId, wsId, "https://comp" + i + ".com/pricing", "PRICING", "DAILY", true, "SUCCESS"});
            snapParams.add(new Object[]{snapId, urlId, wsId, "1111111111111111111111111111111111111111111111111111111111111111", "{}", "LLM_CONSENSUS", Timestamp.from(now)});
            updateUrlParams.add(new Object[]{snapId, urlId});
            ppParams.add(new Object[]{UUID.randomUUID(), snapId, urlId, wsId, "starter", "Starter", 1, new BigDecimal("10.0000"), "USD", "FLAT", "$10", Timestamp.from(now)});
        }

        jdbcTemplate.batchUpdate(
                "INSERT INTO competitors (id, workspace_id, name, domain) VALUES (?, ?, ?, ?)",
                compParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO monitored_urls (id, competitor_id, workspace_id, url, page_type, scan_frequency, is_active, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                urlParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO crawl_snapshots (id, monitored_url_id, workspace_id, content_hash, extracted_data, extraction_method, crawled_at) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)",
                snapParams
        );
        jdbcTemplate.batchUpdate(
                "UPDATE monitored_urls SET baseline_snapshot_id = ? WHERE id = ?",
                updateUrlParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO price_points (id, snapshot_id, monitored_url_id, workspace_id, tier_key, tier_name, tier_rank, monthly_price, currency, pricing_model, price_text, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                ppParams
        );
    }

    private void populateChangeEvents(UUID wsId, int count) {
        List<Object[]> compParams = new ArrayList<>(count);
        List<Object[]> urlParams = new ArrayList<>(count);
        List<Object[]> snapParams = new ArrayList<>(count);
        List<Object[]> eventParams = new ArrayList<>(count);

        Instant now = Instant.now();
        for (int i = 0; i < count; i++) {
            UUID compId = UUID.randomUUID();
            UUID urlId = UUID.randomUUID();
            UUID snapId = UUID.randomUUID();
            UUID eventId = UUID.randomUUID();

            compParams.add(new Object[]{compId, wsId, "Comp " + i, "comp" + i + ".com"});
            urlParams.add(new Object[]{urlId, compId, wsId, "https://comp" + i + ".com/pricing", "PRICING", "DAILY", true, "SUCCESS"});
            snapParams.add(new Object[]{snapId, urlId, wsId, "1111111111111111111111111111111111111111111111111111111111111111", "{}", "LLM_CONSENSUS", Timestamp.from(now)});
            eventParams.add(new Object[]{eventId, wsId, urlId, snapId, "HIGH", "CONFIRMED", "Price updated", "{}", Timestamp.from(now)});
        }

        jdbcTemplate.batchUpdate(
                "INSERT INTO competitors (id, workspace_id, name, domain) VALUES (?, ?, ?, ?)",
                compParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO monitored_urls (id, competitor_id, workspace_id, url, page_type, scan_frequency, is_active, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                urlParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO crawl_snapshots (id, monitored_url_id, workspace_id, content_hash, extracted_data, extraction_method, crawled_at) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)",
                snapParams
        );
        jdbcTemplate.batchUpdate(
                "INSERT INTO change_events (id, workspace_id, monitored_url_id, current_snapshot_id, severity, state, summary_text, diff_payload, detected_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)",
                eventParams
        );
    }
}
