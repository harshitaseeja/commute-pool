package io.github.harshitaseeja.commutepool.app;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.Trips;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Hexagonal rules inside the Spring module (ADR-0004). The domain and application modules can't
 * see Spring at all (their enforcer rules); this keeps the adapters in their lanes.
 *
 * <pre>
 *   adapter.in.web  ──▶ application use cases ──▶ ports ◀── adapter.out.persistence
 * </pre>
 */
@AnalyzeClasses(packages = "io.github.harshitaseeja.commutepool.app", importOptions = ImportOption.DoNotIncludeTests.class)
class AppArchitectureTest {

    private static final String WEB = "..app.adapter.in.web..";
    private static final String PERSISTENCE = "..app.adapter.out.persistence..";

    @ArchTest
    static final ArchRule webDoesNotKnowTheDatabase = noClasses().that().resideInAPackage(WEB)
            .should().dependOnClassesThat().resideInAnyPackage(PERSISTENCE, "org.springframework.jdbc..",
                    "org.springframework.transaction..", "java.sql..");

    @ArchTest
    static final ArchRule persistenceDoesNotKnowTheWeb = noClasses().that().resideInAPackage(PERSISTENCE)
            .should().dependOnClassesThat().resideInAnyPackage(WEB, "org.springframework.web..",
                    "org.springframework.http..");

    @ArchTest
    static final ArchRule controllersGoThroughUseCases = noClasses().that().resideInAPackage(WEB)
            .should().dependOnClassesThat().areAssignableTo(Trips.class)
            .orShould().dependOnClassesThat().areAssignableTo(Transactions.class)
            .because("a controller that loads trips itself skips the use case, and with it the lock and the transaction");
}
