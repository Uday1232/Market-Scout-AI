package com.marketscout;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import java.net.HttpURLConnection;
import java.net.URL;

import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.marketscout", importOptions = ImportOption.DoNotIncludeTests.class)
public class ArchitectureTest {

    private static final String[] ALLOWED_OUTBOUND_PACKAGES = {
        "com.marketscout.fetch..",
        "com.marketscout.extract.llm.."
    };

    /**
     * Rule S1: Outbound HTTP clients and client types must only be used in com.marketscout.fetch
     * or com.marketscout.extract.llm.
     */
    @ArchTest
    public static final ArchRule outbound_http_clients_restricted =
        noClasses()
            .that().resideOutsideOfPackages(ALLOWED_OUTBOUND_PACKAGES)
            .should().dependOnClassesThat(isRestrictedHttpClientType())
            .because("Rule S1: Every outbound HTTP request must go through SafeHttpClient or isolated LLM client");

    /**
     * Rule S1: java.net.URL.openConnection() bypasses SafeHttpClient SSRF protections and is forbidden
     * outside authorized packages.
     */
    @ArchTest
    public static final ArchRule no_url_open_connection =
        noClasses()
            .that().resideOutsideOfPackages(ALLOWED_OUTBOUND_PACKAGES)
            .should().callMethodWhere(
                target(owner(name(URL.class.getName()))).and(target(name("openConnection")))
            )
            .because("Rule S1: java.net.URL.openConnection() bypasses SafeHttpClient SSRF protections");

    /**
     * Rule A4 / Phase 5: com.marketscout.diff must be pure Java and must not depend on LLM packages.
     */
    @ArchTest
    public static final ArchRule diff_must_not_depend_on_llm =
        noClasses()
            .that().resideInAPackage("com.marketscout.diff..")
            .should().dependOnClassesThat().resideInAPackage("com.marketscout.extract.llm..")
            .because("Phase 5: Package com.marketscout.diff must be pure Java and must not depend on LLM packages");

    private static DescribedPredicate<JavaClass> isRestrictedHttpClientType() {
        return new DescribedPredicate<>("restricted outbound HTTP client type") {
            @Override
            public boolean test(JavaClass javaClass) {
                String name = javaClass.getName();
                String packageName = javaClass.getPackageName();

                // Apache HttpClient 5
                if (packageName.startsWith("org.apache.hc.")) {
                    return true;
                }
                // java.net.http (HttpClient, HttpRequest, HttpResponse, etc.)
                if (packageName.startsWith("java.net.http")) {
                    return true;
                }
                // HttpURLConnection
                if (name.equals(HttpURLConnection.class.getName())
                        || name.equals("sun.net.www.protocol.http.HttpURLConnection")) {
                    return true;
                }
                // Spring HTTP clients
                if (name.equals("org.springframework.web.client.RestTemplate")
                        || name.equals("org.springframework.web.client.RestClient")
                        || name.equals("org.springframework.web.reactive.function.client.WebClient")) {
                    return true;
                }
                return false;
            }
        };
    }
}
