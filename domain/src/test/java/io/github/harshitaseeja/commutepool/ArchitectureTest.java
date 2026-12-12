package io.github.harshitaseeja.commutepool;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import java.time.Clock;
import java.time.Instant;
import java.util.Random;
import java.util.UUID;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Layering rules for the domain, checked on every build (ArchUnit reads the compiled classes).
 *
 * <pre>
 *   common               argument checks; depends on nothing
 *   geo  rider  driver   only on common
 *     \   |   /
 *       trip             routes, trips, bookings, seats, the live-trip rules
 *        |
 *     matching           who can ride with whom
 *        |
 *       live             what riders see of a started trip
 * </pre>
 */
@AnalyzeClasses(packages = "io.github.harshitaseeja.commutepool", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String ROOT = "io.github.harshitaseeja.commutepool.";

    @ArchTest
    static final ArchRule noCyclesBetweenPackages =
            slices().matching(ROOT + "(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule commonDependsOnNoOtherDomainPackage = noClasses()
            .that().resideInAPackage(ROOT + "common..")
            .should().dependOnClassesThat().resideInAnyPackage(ROOT + "geo..", ROOT + "rider..", ROOT + "trip..",
                    ROOT + "matching..");

    @ArchTest
    static final ArchRule geoDependsOnNoOtherDomainPackage = noClasses()
            .that().resideInAPackage(ROOT + "geo..")
            .should().dependOnClassesThat().resideInAnyPackage(ROOT + "rider..", ROOT + "trip..", ROOT + "matching..");

    @ArchTest
    static final ArchRule riderDependsOnNoOtherDomainPackage = noClasses()
            .that().resideInAPackage(ROOT + "rider..")
            .should().dependOnClassesThat().resideInAnyPackage(ROOT + "geo..", ROOT + "trip..", ROOT + "matching..");

    @ArchTest
    static final ArchRule driverDependsOnNoOtherDomainPackage = noClasses()
            .that().resideInAPackage(ROOT + "driver..")
            .should().dependOnClassesThat().resideInAnyPackage(ROOT + "geo..", ROOT + "rider..", ROOT + "trip..",
                    ROOT + "matching..", ROOT + "live..");

    @ArchTest
    static final ArchRule nothingButLiveKnowsAboutLive = noClasses()
            .that().resideOutsideOfPackage(ROOT + "live..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + "live..");

    @ArchTest
    static final ArchRule tripDoesNotKnowAboutMatching = noClasses()
            .that().resideInAPackage(ROOT + "trip..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + "matching..");

    @ArchTest
    static final ArchRule timeIsPassedInNotRead = noClasses()
            .should().callMethod(Instant.class, "now")
            .orShould().dependOnClassesThat().areAssignableTo(Clock.class)
            .because("domain code takes 'now' as a parameter, so tests and replays control time");

    @ArchTest
    static final ArchRule noHiddenRandomness = noClasses()
            .should().dependOnClassesThat().areAssignableTo(Random.class)
            .orShould().callMethod(UUID.class, "randomUUID")
            .orShould().callMethod(Math.class, "random")
            .because("seeded demos must be reproducible; ids and randomness come in from outside");
}
