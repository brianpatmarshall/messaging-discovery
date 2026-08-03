package com.boeing.msgdiscovery.scanner;

import com.boeing.msgdiscovery.model.DestinationRef;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;
import com.boeing.msgdiscovery.model.WrapperType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end tests over a small fixture estate that deliberately contains every shape the
 * scanner has to handle: a direct vendor integration, an in-house wrapper, a file that
 * only reaches messaging through that wrapper, a Spring Kafka class, a JNDI-era JBossMQ
 * client, and one control file full of messaging-sounding names that is not messaging at all.
 */
class MessagingScannerTest {

    private static ScanResult result;

    @BeforeAll
    static void scanFixtureEstate() throws IOException, URISyntaxException {
        Path estate = Paths.get(
            MessagingScannerTest.class.getResource("/sample-estate").toURI());
        result = new MessagingScanner().scan(estate);
    }

    @Test
    @DisplayName("finds every messaging system present in the estate")
    void findsAllSystems() {
        assertThat(result.systemsFound()).contains(
            MessagingSystem.ACTIVEMQ,
            MessagingSystem.KAFKA,
            MessagingSystem.JBOSSMQ,
            MessagingSystem.JMS_GENERIC,
            MessagingSystem.HOME_GROWN);
    }

    @Test
    @DisplayName("identifies the in-house MessageBus as a home-grown wrapper over ActiveMQ")
    void identifiesWrapper() {
        List<WrapperType> wrappers = result.wrappers();

        assertThat(wrappers)
            .extracting(WrapperType::simpleName)
            .contains("MessageBus");

        WrapperType bus = wrappers.stream()
            .filter(w -> w.simpleName().equals("MessageBus"))
            .findFirst()
            .orElseThrow();

        assertThat(bus.fqn()).isEqualTo("com.acme.platform.messaging.MessageBus");
        assertThat(bus.systems()).contains(MessagingSystem.ACTIVEMQ);
        assertThat(bus.apiMethods()).contains("publish", "receive");
    }

    @Test
    @DisplayName("connects OrderService to ActiveMQ even though it never names a broker")
    void connectsWrapperCallerToUnderlyingBroker() {
        List<SystemLink> orderServiceLinks = linksFor("OrderService.java");

        assertThat(orderServiceLinks)
            .describedAs("OrderService reaches ActiveMQ only through MessageBus")
            .anySatisfy(link -> {
                assertThat(link.system()).isEqualTo(MessagingSystem.ACTIVEMQ);
                assertThat(link.role()).isEqualTo(UsageRole.USES);
                assertThat(link.viaWrapper()).isTrue();
            });

        assertThat(orderServiceLinks)
            .extracting(SystemLink::system)
            .contains(MessagingSystem.HOME_GROWN);
    }

    @Test
    @DisplayName("marks MessageBus as defining ActiveMQ, not merely using it")
    void wrapperDeclarationDefinesTheSystem() {
        assertThat(linksFor("MessageBus.java"))
            .anySatisfy(link -> {
                assertThat(link.system()).isEqualTo(MessagingSystem.ACTIVEMQ);
                assertThat(link.role()).isEqualTo(UsageRole.DEFINES);
            });
    }

    @Test
    @DisplayName("attributes the JNDI-era gateway to JBossMQ via its jnp:// provider URL")
    void detectsLegacyJbossViaJnpUrl() {
        assertThat(linksFor("LegacyQueueSender.java"))
            .extracting(SystemLink::system)
            .contains(MessagingSystem.JBOSSMQ, MessagingSystem.JMS_GENERIC);
    }

    @Test
    @DisplayName("detects Spring Kafka producing and listening in the same class")
    void detectsKafka() {
        List<SystemLink> links = linksFor("OrderEventPublisher.java");

        assertThat(links).extracting(SystemLink::system).contains(MessagingSystem.KAFKA);
        assertThat(links)
            .filteredOn(link -> link.system() == MessagingSystem.KAFKA)
            .extracting(SystemLink::confidence)
            .allSatisfy(confidence -> assertThat(confidence).isGreaterThan(50));
    }

    @Test
    @DisplayName("does not report a file whose only crime is owning nouns like Queue and Message")
    void ignoresLookalikeFile() {
        assertThat(linksFor("InvoiceFormatter.java"))
            .describedAs("java.util.Queue and a local Message record are not messaging")
            .isEmpty();

        assertThat(result.wrappers())
            .extracting(WrapperType::simpleName)
            .doesNotContain("InvoiceFormatter");
    }

    @Test
    @DisplayName("collects queue and topic names from calls, annotations and JNDI strings")
    void collectsDestinations() {
        List<String> names = result.destinations().stream().map(DestinationRef::name).toList();

        assertThat(names).contains(
            "ORDER.SUBMIT.Q",       // literal passed to the wrapper
            "orders.created",       // KafkaTemplate.send first argument
            "orders.shipped",       // @KafkaListener topics attribute
            "LEGACY.ORDERS");       // queue/LEGACY.ORDERS JNDI name

        assertThat(result.destinations())
            .filteredOn(d -> d.name().equals("orders.shipped"))
            .allSatisfy(d -> {
                assertThat(d.kind()).isEqualTo(DestinationRef.DestinationKind.TOPIC);
                assertThat(d.system()).isEqualTo(MessagingSystem.KAFKA);
            });
    }

    @Test
    @DisplayName("reads broker endpoints out of application.properties")
    void readsConfigFiles() {
        assertThat(linksFor("application.properties"))
            .extracting(SystemLink::system)
            .contains(MessagingSystem.ACTIVEMQ, MessagingSystem.KAFKA, MessagingSystem.JBOSSMQ);
    }

    @Test
    @DisplayName("reads messaging client dependencies out of pom.xml")
    void readsBuildFiles() {
        assertThat(result.evidence())
            .filteredOn(e -> e.filePath().endsWith("legacy-gateway/pom.xml"))
            .extracting(e -> e.system())
            .contains(MessagingSystem.JBOSSMQ);
    }

    @Test
    @DisplayName("keeps the graph to files that actually matter")
    void onlyReportsFilesWithFindings() {
        assertThat(result.stats().filesWithFindings())
            .isLessThan(result.stats().javaFilesScanned()
                + result.stats().configFilesScanned()
                + result.stats().buildFilesScanned());

        assertThat(result.files())
            .extracting(f -> f.fileName())
            .doesNotContain("InvoiceFormatter.java");
    }

    private List<SystemLink> linksFor(String fileName) {
        return result.links().stream()
            .filter(link -> link.filePath().replace('\\', '/').endsWith("/" + fileName))
            .toList();
    }
}
