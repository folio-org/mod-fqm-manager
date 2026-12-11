package org.folio.fqm.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.folio.querytool.domain.dto.EntityType;
import org.folio.querytool.domain.dto.EntityTypeSource;
import org.folio.querytool.domain.dto.EntityTypeSourceEntityType;
import org.folio.querytool.domain.dto.JoinDirection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Guards the contract of {@code composite_request_collection_analysis} (MODFQMMGR-1181) against the real
 * {@code .json5} definitions and the real English translations:
 * <ul>
 *   <li>rooted in the generated Request entity type, which is the only source without a join;</li>
 *   <li>every related record is optional (left join), so a missing/anonymized patron, missing Inventory records or an
 *       item-less title-level request can never remove a Request from the results; and since every join is a left join
 *       on a related record's unique id, the result keeps exactly one row per Request;</li>
 *   <li>the deprecated requester/proxy patron-group snapshots are not exposed by the root entity type;</li>
 *   <li>every source alias, the entity type name and a row-grain description are translated.</li>
 * </ul>
 */
class RequestCollectionAnalysisEntityTypeTest {

  private static final String COMPOSITE = "/entity-types/circulation/composite_request_collection_analysis.json5";
  private static final String REQUEST =
    "/entity-types/external/circulation/mod-circulation-storage/mod_circulation_storage__request.json5";
  private static final UUID REQUEST_ENTITY_TYPE_ID = UUID.fromString("a969695a-6d91-5639-ba63-b6597b2954ed");
  private static final UUID CANCELLATION_REASON_ENTITY_TYPE_ID = UUID.fromString(
    "c2eb70b0-9391-5015-8ed6-b3e01adeefe8"
  );
  private static final String TRANSLATION_PREFIX = "entityType.composite_request_collection_analysis";

  /** Related records that must be reachable from the composite. */
  private static final Set<String> EXPECTED_ALIASES = Set.of(
    "requests",
    "users",
    "groups",
    "instance",
    "holdings",
    "holdings_effective_location",
    "items",
    "item_material_type",
    "item_effective_location",
    "pickup_service_point",
    "retrieval_service_point",
    "cancellation_reason",
    "created_by_user",
    "updated_by_user"
  );

  private static final ObjectMapper JSON5 = JSON5ObjectMapperFactory.create();

  private static EntityType composite;
  private static EntityType request;

  @BeforeAll
  static void loadDefinitions() throws IOException {
    composite = load(COMPOSITE);
    request = load(REQUEST);
  }

  @Test
  void isPublicAndRootedInTheGeneratedRequestEntityType() {
    assertEquals("composite_request_collection_analysis", composite.getName());
    assertEquals(Boolean.FALSE, composite.getPrivate());
    assertEquals(Boolean.FALSE, request.getPrivate(), "The generated Request entity type must be public");

    List<EntityTypeSourceEntityType> roots = entitySources()
      .stream()
      .filter(source -> source.getSourceField() == null)
      .toList();
    assertEquals(1, roots.size(), "Exactly one source (the Request) may be unjoined");
    assertEquals("requests", roots.get(0).getAlias());
    assertEquals(REQUEST_ENTITY_TYPE_ID, roots.get(0).getTargetId());
    assertEquals(Boolean.TRUE, roots.get(0).getUseIdColumns());
  }

  @Test
  void exposesAllApprovedRelatedRecords() {
    assertEquals(
      EXPECTED_ALIASES,
      entitySources().stream().map(EntityTypeSourceEntityType::getAlias).collect(Collectors.toSet())
    );
    assertTrue(
      entitySources().stream().anyMatch(s -> CANCELLATION_REASON_ENTITY_TYPE_ID.equals(s.getTargetId())),
      "Cancellation reason must be joined"
    );
  }

  @Test
  void everyRelatedRecordIsAnOptionalLeftJoinOnId() {
    for (EntityTypeSourceEntityType source : entitySources()) {
      if (source.getSourceField() == null) {
        continue;
      }
      assertEquals(
        JoinDirection.LEFT,
        source.getOverrideJoinDirection(),
        "Source '" + source.getAlias() + "' must be a left join so unresolved relationships keep the Request"
      );
      assertEquals(
        "id",
        source.getTargetField(),
        "Source '" + source.getAlias() + "' must join on the related record's unique id to keep one row per Request"
      );
    }
  }

  @Test
  void doesNotExposeDeprecatedPatronGroupSnapshots() {
    assertTrue(
      request.getColumns().stream().noneMatch(column -> column.getName().toLowerCase().contains("patron_group")),
      "requester.patronGroup / proxy.patronGroup snapshots are deprecated and must not be exposed"
    );
  }

  @Test
  void isTranslatedWithRowGrainDescription() throws IOException {
    JsonNode translations = JSON5.readTree(Files.readString(Path.of("translations/mod-fqm-manager/en.json")));

    assertTrue(translations.has(TRANSLATION_PREFIX), "Missing entity type name translation");
    assertTrue(translations.has(TRANSLATION_PREFIX + "._description"), "Missing description translation");
    assertTrue(
      translations.get(TRANSLATION_PREFIX + "._description").asString().contains("each record is a request"),
      "Description must state the row grain"
    );
    for (String alias : EXPECTED_ALIASES) {
      assertTrue(translations.has(TRANSLATION_PREFIX + "." + alias), "Missing translation for alias " + alias);
    }
    assertFalse(
      translations.get(TRANSLATION_PREFIX + ".requests").asString().isBlank(),
      "The Request alias label must be set"
    );
  }

  private static List<EntityTypeSourceEntityType> entitySources() {
    return composite
      .getSources()
      .stream()
      .filter(EntityTypeSourceEntityType.class::isInstance)
      .map(EntityTypeSourceEntityType.class::cast)
      .toList();
  }

  private static EntityType load(String resource) throws IOException {
    try (InputStream in = RequestCollectionAnalysisEntityTypeTest.class.getResourceAsStream(resource)) {
      assertNotNull(in, "Missing entity type resource: " + resource);
      return JSON5.readValue(in, EntityType.class);
    }
  }
}
