package org.folio.fqm.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.folio.fql.model.ContainsCondition;
import org.folio.fql.model.field.FqlField;
import org.folio.fqm.exception.InvalidEntityTypeDefinitionException;
import org.folio.fqm.exception.InvalidFqlException;
import org.folio.fqm.utils.MarcSqlFactory.MarcQueryContext;
import org.folio.querytool.domain.dto.EntityDataType;
import org.folio.querytool.domain.dto.EntityType;
import org.folio.querytool.domain.dto.EntityTypeColumn;
import org.folio.querytool.domain.dto.MarcType;
import org.junit.jupiter.api.Test;

/**
 * Covers the SQL that mod-fqm-manager layers onto MARC fields: synthetic column value getters and the query
 * context clauses. Field-name parsing, recognition, and metadata-only column generation are owned and tested by
 * the shared lib (org.folio.fql.service.MarcFieldFactoryTest), so they are intentionally not re-tested here.
 */
class MarcSqlFactoryTest {

  private static final String MARC_RECORD_ID_GETTER = "\"record_lb\".id";
  private static final String MARC_BIB_ID_GETTER = "\"bib_record_lb\".id";
  private static final String MARC_AUTHORITY_ID_GETTER = "\"authority_record_lb\".id";

  // ---- Synthetic column SQL -------------------------------------------------------------------------------

  @Test
  void shouldCreateSubfieldSyntheticColumn() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_a", "diku").orElseThrow();

    assertEquals("marc_245_a", column.getName());
    assertEquals("MARC 245$a", column.getLabelAlias());
    assertInstanceOf(MarcType.class, column.getDataType());
    assertEquals("lower(:value)", column.getValueFunction());
    assertSqlEquals(expectedSubfieldValueGetter("diku", "245", "a"), column.getValueGetter());
    assertEquals("lower(marc.value)", column.getFilterValueGetter());
    // Empty MARC fields must come back as [] (not null) so they aren't dropped by null-omitting serializers.
    assertTrue(column.getValueGetter().contains("COALESCE("));
    assertTrue(column.getValueGetter().contains("'[]'::jsonb"));
  }

  @Test
  void shouldCreateTagOnlySyntheticColumn() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245", "diku").orElseThrow();

    assertEquals("marc_245", column.getName());
    assertEquals("MARC 245", column.getLabelAlias());
    assertInstanceOf(MarcType.class, column.getDataType());
    assertEquals("lower(marc.value)", column.getFilterValueGetter());
    // Tag-only: the value-getter filters on the tag but not a subfield, so it matches any subfield.
    assertTrue(column.getValueGetter().contains("marc.field_no = '245'"));
    assertFalse(column.getValueGetter().contains("subfield_no"));
  }

  @Test
  void shouldCreateIndicatorSyntheticColumn() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1", "diku").orElseThrow();

    assertEquals("MARC 245 ind1", column.getLabelAlias());
    assertEquals("lower(marc.ind1)", column.getFilterValueGetter());
    assertEquals("lower(:value)", column.getValueFunction());
    // Indicators are deduplicated (DISTINCT) so a multi-subfield field doesn't return repeated values, and the
    // stored blank '#' is shown as a backslash.
    assertTrue(column.getValueGetter().contains("jsonb_agg(DISTINCT replace(marc.ind1, '#', '\\'))"));
    assertTrue(column.getValueGetter().contains("FILTER (WHERE marc.ind1 IS NOT NULL)"));
    assertFalse(column.getValueGetter().contains("subfield_no"));
  }

  @Test
  void shouldCreateConstrainedSubfieldSyntheticColumn() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1_7_a", "diku").orElseThrow();

    assertEquals("MARC 245 ind1=7 $a", column.getLabelAlias());
    assertEquals("lower(marc.value)", column.getFilterValueGetter());
    // Value target (no DISTINCT), aggregated only from rows matching the fixed indicator + subfield.
    assertTrue(column.getValueGetter().contains("jsonb_agg(marc.value)"));
    assertFalse(column.getValueGetter().contains("DISTINCT"));
    assertTrue(column.getValueGetter().contains("lower(marc.ind1) = '7'"));
    assertTrue(column.getValueGetter().contains("marc.subfield_no = 'a'"));
  }

  @Test
  void shouldCreateConstrainedFieldSyntheticColumn() {
    // marc_245_ind1_0: whole-field value narrowed to occurrences with ind1=0 (no subfield, no indicator target).
    EntityTypeColumn column =
      MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1_0", "diku").orElseThrow();

    assertEquals("MARC 245 ind1=0", column.getLabelAlias());
    // A value target (like a subfield/tag), so it gets the value column and the full operator set -- not the
    // indicator column. Constrained by the indicator, but matching any subfield of the field.
    assertEquals("lower(marc.value)", column.getFilterValueGetter());
    assertTrue(column.getValueGetter().contains("jsonb_agg(marc.value)"));
    assertFalse(column.getValueGetter().contains("DISTINCT"));
    assertTrue(column.getValueGetter().contains("lower(marc.ind1) = '0'"));
    assertFalse(column.getValueGetter().contains("subfield_no"));
  }

  @Test
  void shouldCreateDualIndicatorConstrainedFieldSyntheticColumn() {
    EntityTypeColumn column =
      MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1_1_ind2_2", "diku").orElseThrow();

    assertEquals("MARC 245 ind1=1 ind2=2", column.getLabelAlias());
    assertEquals("lower(marc.value)", column.getFilterValueGetter());
    assertTrue(column.getValueGetter().contains("lower(marc.ind1) = '1'"));
    assertTrue(column.getValueGetter().contains("lower(marc.ind2) = '2'"));
    assertFalse(column.getValueGetter().contains("subfield_no"));
  }

  @Test
  void shouldInterpolateTenantIdWhenProvided() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(
      entityTypeWithMarcSupport(),
      "marc_245_a",
      "diku"
    ).orElseThrow();

    assertTrue(column.getValueGetter().contains("diku_mod_fqm_manager.src_srs_marc_indexers"));
    assertFalse(column.getValueGetter().contains("${tenant_id}"));
  }

  @Test
  void shouldCreateSourcePrefixedSyntheticColumnUsingItsSourceCorrelation() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(
      compositeEntityTypeWithMarcSupport(), "marc_authority.marc_100_a", "diku").orElseThrow();

    // Keeps the fully-qualified name; label is the (un-prefixed) MARC label.
    assertEquals("marc_authority.marc_100_a", column.getName());
    assertEquals("MARC 100$a", column.getLabelAlias());
    // Correlates against the *authority* source's id-getter, not the bib one — the field's prefix selects it.
    assertTrue(column.getValueGetter().contains("marc.marc_id = " + MARC_AUTHORITY_ID_GETTER));
    assertFalse(column.getValueGetter().contains("bib_record_lb"));
    assertTrue(column.getValueGetter().contains("marc.field_no = '100'"));
    assertTrue(column.getValueGetter().contains("marc.subfield_no = 'a'"));
  }

  @Test
  void shouldReturnEmptyForSourcePrefixedFieldWithUndeclaredSource() {
    // marc_holdings has no placeholder on this composite, so the field is not synthesizable.
    assertEquals(Optional.empty(),
      MarcSqlFactory.createSyntheticColumn(compositeEntityTypeWithMarcSupport(), "marc_holdings.marc_245_a", "diku"));
  }

  @Test
  void shouldReturnEmptyForInvalidMarcFieldName() {
    assertEquals(Optional.empty(), MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_24_a", null));
  }

  @Test
  void shouldReturnEmptyWhenEntityTypeHasNoMarcPlaceholder() {
    EntityType entityType = new EntityType()
      .id(UUID.randomUUID().toString())
      .name("no-marc")
      .columns(List.of(
        new EntityTypeColumn().name("matched_id").dataType(new EntityDataType().dataType("rangedUUIDType"))
      ));

    assertEquals(Optional.empty(), MarcSqlFactory.createSyntheticColumn(entityType, "marc_245_a", null));
  }

  @Test
  void shouldThrowWhenMarcPlaceholderOmitsCorrelationValueGetter() {
    EntityType entityType = new EntityType()
      .id(UUID.randomUUID().toString())
      .name("test")
      .columns(List.of(
        new EntityTypeColumn()
          .name("marc")
          .dataType(new MarcType().dataType("marcType"))
      ));

    assertThrows(
      InvalidEntityTypeDefinitionException.class,
      () -> MarcSqlFactory.createSyntheticColumn(entityType, "marc_245_a", null)
    );
  }

  @Test
  void shouldThrowWhenMarcPlaceholderValueGetterIsBlank() {
    EntityType entityType = new EntityType()
      .id(UUID.randomUUID().toString())
      .name("blank-getter")
      .columns(List.of(
        new EntityTypeColumn().name("marc").dataType(new MarcType().dataType("marcType")).valueGetter("   ")
      ));

    assertThrows(
      InvalidEntityTypeDefinitionException.class,
      () -> MarcSqlFactory.createSyntheticColumn(entityType, "marc_245_a", null)
    );
  }

  @Test
  void shouldThrowWhenSynthesizingMarcColumnWithBlankTenant() {
    EntityType entityType = entityTypeWithMarcSupport();

    assertThrows(
      IllegalArgumentException.class,
      () -> MarcSqlFactory.createSyntheticColumn(entityType, "marc_245_a", "   ")
    );
  }

  // ---- addSyntheticColumns orchestration -------------------------------------------------------------------

  @Test
  void shouldAddSyntheticColumnsForReferencedMarcFields() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(
      entityTypeWithMarcSupport(),
      List.of("marc_245_a", "field_that_is_not_marc"),
      "diku"
    );

    assertEquals(
      List.of("matched_id", "marc", "marc_245_a"),
      entityType.getColumns().stream().map(EntityTypeColumn::getName).toList()
    );
  }

  @Test
  void shouldNotMutateOriginalEntityTypeWhenAddingSyntheticColumns() {
    EntityType originalEntityType = entityTypeWithMarcSupport();

    EntityType augmentedEntityType = MarcSqlFactory.addSyntheticColumns(
      originalEntityType,
      List.of("marc_245_a"),
      "diku"
    );

    assertEquals(
      List.of("matched_id", "marc"),
      originalEntityType.getColumns().stream().map(EntityTypeColumn::getName).toList()
    );
    assertEquals(
      List.of("matched_id", "marc", "marc_245_a"),
      augmentedEntityType.getColumns().stream().map(EntityTypeColumn::getName).toList()
    );
  }

  @Test
  void shouldAddSyntheticColumnsFromRawQueryString() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(
      entityTypeWithMarcSupport(),
      "{\"marc_245_a\": {\"$contains\": \"Shakespeare\"}}",
      "diku"
    );

    assertEquals(
      List.of("matched_id", "marc", "marc_245_a"),
      entityType.getColumns().stream().map(EntityTypeColumn::getName).toList()
    );
  }

  @Test
  void shouldThrowWhenSynthesizingFromFqlConditionWithoutTenant() {
    EntityType entityType = entityTypeWithMarcSupport();
    ContainsCondition condition = new ContainsCondition(new FqlField("marc_245_a"), "Shakespeare");

    assertThrows(
      IllegalArgumentException.class,
      () -> MarcSqlFactory.addSyntheticColumns(entityType, condition, null)
    );
  }

  @Test
  void shouldThrowWhenSynthesizingFromCollectionWithoutTenant() {
    EntityType entityType = entityTypeWithMarcSupport();
    List<String> fieldNames = List.of("marc_245_a");

    assertThrows(
      IllegalArgumentException.class,
      () -> MarcSqlFactory.addSyntheticColumns(entityType, fieldNames, null)
    );
  }

  @Test
  void shouldReturnEntityTypeUnchangedWhenNoFieldNamesToAdd() {
    EntityType entityType = entityTypeWithMarcSupport();

    // null collection
    assertEquals(entityType, MarcSqlFactory.addSyntheticColumns(entityType, (Collection<String>) null, "diku"));
    // empty collection
    assertEquals(entityType, MarcSqlFactory.addSyntheticColumns(entityType, List.of(), "diku"));

    // entity type with null columns
    EntityType noColumns = new EntityType().id(UUID.randomUUID().toString()).name("no-columns").columns(null);
    EntityType result = MarcSqlFactory.addSyntheticColumns(noColumns, List.of("marc_245_a"), "diku");
    assertNull(result.getColumns());
  }

  @Test
  void shouldSkipNullAndAlreadyPresentFieldNames() {
    // "marc" is already present (the placeholder), null should be skipped, only marc_245_a is added.
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(
      entityTypeWithMarcSupport(),
      Arrays.asList("marc", null, "marc_245_a"),
      "diku"
    );

    assertEquals(
      List.of("matched_id", "marc", "marc_245_a"),
      entityType.getColumns().stream().map(EntityTypeColumn::getName).toList()
    );
  }

  // ---- Query context clauses -------------------------------------------------------------------------------

  @Test
  void shouldBuildQueryContextAndItsClauses() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245_a"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_245_a").orElseThrow();

    String table = "diku_mod_fqm_manager.src_srs_marc_indexers";
    String where = "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and marc.subfield_no = 'a'";
    String subqueryPrefix = "select 1 from " + table + " marc where " + where;

    assertEquals("245", context.marcField().tag());
    assertEquals("a", context.marcField().subfield());
    assertEquals(table, context.tableName());
    assertEquals(MARC_RECORD_ID_GETTER, context.marcIdGetter());
    assertEquals("lower(marc.value)", context.filterValueGetter());

    assertEquals(where, context.whereClause());
    assertEquals(
      "exists (" + subqueryPrefix + " and lower(marc.value) = {0})",
      context.existsClause("=", true)
    );
    assertEquals(
      "not exists (" + subqueryPrefix + " and lower(marc.value) = {0})",
      context.existsClause("=", false)
    );
    assertEquals(
      "exists (" + subqueryPrefix + " and strpos(lower(marc.value), {0}) > 0)",
      context.existsClause("strpos(%s, {0}) > 0")
    );
    assertEquals(
      "exists (" + subqueryPrefix + " and lower(marc.value) is not null and lower(marc.value) <> '')",
      context.presenceClause()
    );
  }

  @Test
  void shouldBuildQueryContextForSourcePrefixedField() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(
      compositeEntityTypeWithMarcSupport(), List.of("marc_bib.marc_245_a"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_bib.marc_245_a").orElseThrow();

    assertEquals("245", context.marcField().tag());
    assertEquals("a", context.marcField().subfield());
    // Correlation uses the bib source's id-getter (the field's prefix selected the bib placeholder).
    assertEquals(MARC_BIB_ID_GETTER, context.marcIdGetter());
    assertEquals(
      "marc.marc_id = " + MARC_BIB_ID_GETTER + " and marc.field_no = '245' and marc.subfield_no = 'a'",
      context.whereClause()
    );
  }

  @Test
  void shouldBuildIndicatorQueryContext() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245_ind1"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_245_ind1").orElseThrow();

    assertEquals("lower(marc.ind1)", context.filterValueGetter());
    // No subfield_no constraint; comparison is against the indicator column.
    assertEquals("marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245'", context.whereClause());
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers marc where "
        + "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and lower(marc.ind1) = {0})",
      context.existsClause("=", true)
    );
  }

  @Test
  void shouldBuildConstrainedSubfieldQueryContext() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245_ind1_7_a"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_245_ind1_7_a").orElseThrow();

    // Same-row constraint: field_no + fixed indicator + subfield_no, targeting the value column.
    assertEquals(
      "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and lower(marc.ind1) = '7' and marc.subfield_no = 'a'",
      context.whereClause()
    );
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers marc where "
        + "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and lower(marc.ind1) = '7' and marc.subfield_no = 'a' "
        + "and lower(marc.value) = {0})",
      context.existsClause("=", true)
    );
  }

  @Test
  void shouldCreateDualIndicatorSubfieldColumn() {
    // marc_245_ind1_1_ind2_2_a -> value target, constrained by ind1, ind2, and the subfield.
    EntityTypeColumn column = MarcSqlFactory
      .createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1_1_ind2_2_a", "diku")
      .orElseThrow();

    assertEquals("MARC 245 ind1=1 ind2=2 $a", column.getLabelAlias());
    assertEquals("lower(marc.value)", column.getFilterValueGetter());
    assertTrue(column.getValueGetter().contains("jsonb_agg(marc.value)"));
    assertFalse(column.getValueGetter().contains("DISTINCT"));
    assertTrue(column.getValueGetter().contains("lower(marc.ind1) = '1'"));
    assertTrue(column.getValueGetter().contains("lower(marc.ind2) = '2'"));
    assertTrue(column.getValueGetter().contains("marc.subfield_no = 'a'"));
  }

  @Test
  void shouldBuildDualIndicatorSubfieldQueryContext() {
    EntityType entityType = MarcSqlFactory
      .addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245_ind1_1_ind2_2_a"), "diku");

    MarcQueryContext context = MarcSqlFactory
      .createQueryContext(entityType, "marc_245_ind1_1_ind2_2_a")
      .orElseThrow();

    assertEquals(
      "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and lower(marc.ind1) = '1' "
        + "and lower(marc.ind2) = '2' and marc.subfield_no = 'a'",
      context.whereClause()
    );
    assertEquals("lower(marc.value)", context.filterValueGetter());
  }

  @Test
  void shouldCreateConstrainedIndicatorTargetColumn() {
    // marc_245_ind1_1_ind2 -> target ind2 (DISTINCT), constrained by ind1=1; no subfield.
    EntityTypeColumn column = MarcSqlFactory
      .createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1_1_ind2", "diku")
      .orElseThrow();

    assertEquals("MARC 245 ind1=1 ind2", column.getLabelAlias());
    assertEquals("lower(marc.ind2)", column.getFilterValueGetter());
    assertTrue(column.getValueGetter().contains("jsonb_agg(DISTINCT replace(marc.ind2, '#', '\\'))"));
    assertTrue(column.getValueGetter().contains("lower(marc.ind1) = '1'"));
    assertFalse(column.getValueGetter().contains("subfield_no"));
  }

  @Test
  void shouldBuildConstrainedIndicatorTargetQueryContext() {
    // marc_245_ind2_1_ind1 -> target ind1, constrained by ind2=1 (mirror ordering).
    EntityType entityType = MarcSqlFactory
      .addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245_ind2_1_ind1"), "diku");

    MarcQueryContext context = MarcSqlFactory
      .createQueryContext(entityType, "marc_245_ind2_1_ind1")
      .orElseThrow();

    assertEquals("lower(marc.ind1)", context.filterValueGetter());
    assertEquals(
      "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and lower(marc.ind2) = '1'",
      context.whereClause()
    );
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers marc where "
        + "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245' and lower(marc.ind2) = '1' "
        + "and lower(marc.ind1) = {0})",
      context.existsClause("=", true)
    );
  }

  @Test
  void shouldMapBlankIndicatorToStoredHashInSql() {
    // The public "blank" token maps to the stored '#' in generated SQL, while the label stays readable.
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245_ind1_blank_a"), "diku");
    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_245_ind1_blank_a").orElseThrow();
    assertTrue(context.whereClause().contains("lower(marc.ind1) = '#'"));

    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_245_ind1_blank_a", "diku").orElseThrow();
    assertEquals("MARC 245 ind1=blank $a", column.getLabelAlias());
    assertTrue(column.getValueGetter().contains("lower(marc.ind1) = '#'"));
  }

  @Test
  void shouldBuildTagOnlyQueryContextWithoutSubfieldPredicate() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_245"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_245").orElseThrow();

    assertEquals("245", context.marcField().tag());
    assertNull(context.marcField().subfield());
    // No subfield_no constraint -> matches any subfield of the tag.
    assertEquals("marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '245'", context.whereClause());
    assertFalse(context.existsClause("=", true).contains("subfield_no"));
  }

  @Test
  void shouldReturnEmptyQueryContextForInvalidName() {
    assertEquals(Optional.empty(), MarcSqlFactory.createQueryContext(entityTypeWithMarcSupport(), "marc_24_a"));
  }

  @Test
  void shouldReturnEmptyQueryContextWhenNoPlaceholder() {
    EntityType entityType = new EntityType()
      .id(UUID.randomUUID().toString())
      .name("no-marc")
      .columns(List.of(
        new EntityTypeColumn().name("marc_245_a").dataType(new MarcType().dataType("marcType")).valueGetter("x")
      ));

    assertEquals(Optional.empty(), MarcSqlFactory.createQueryContext(entityType, "marc_245_a"));
  }

  @Test
  void shouldReturnEmptyQueryContextWhenSyntheticFieldNotPresent() {
    // Placeholder present, but marc_245_a has not been synthesized onto the entity type.
    assertEquals(Optional.empty(), MarcSqlFactory.createQueryContext(entityTypeWithMarcSupport(), "marc_245_a"));
  }

  @Test
  void shouldReturnEmptyQueryContextWhenCorrelationOrValueGetterMissing() {
    String validSyntheticGetter = "(SELECT 1 FROM x marc WHERE marc.marc_id = id)";

    // marcIdGetter null (placeholder has no valueGetter)
    assertEquals(Optional.empty(),
      MarcSqlFactory.createQueryContext(entityTypeForContext(null, validSyntheticGetter), "marc_245_a"));
    // marcIdGetter blank
    assertEquals(Optional.empty(),
      MarcSqlFactory.createQueryContext(entityTypeForContext("   ", validSyntheticGetter), "marc_245_a"));
    // synthetic valueGetter null
    assertEquals(Optional.empty(),
      MarcSqlFactory.createQueryContext(entityTypeForContext("getter", null), "marc_245_a"));
    // synthetic valueGetter blank
    assertEquals(Optional.empty(),
      MarcSqlFactory.createQueryContext(entityTypeForContext("getter", "   "), "marc_245_a"));
  }

  @Test
  void shouldReturnEmptyQueryContextWhenTableNameNotExtractable() {
    // valueGetter is present and non-blank but has no "FROM <table> marc", so the table can't be extracted.
    assertEquals(Optional.empty(),
      MarcSqlFactory.createQueryContext(entityTypeForContext("getter", "SELECT 1"), "marc_245_a"));
  }

  // ---- Leader positions ----------------------------------------------------------------------------------

  @Test
  void shouldCreateLeaderSinglePositionSyntheticColumn() {
    EntityTypeColumn column =
      MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_ldr_p06", "diku").orElseThrow();

    assertEquals("marc_ldr_p06", column.getName());
    // The label comes from lib-fqm-query-processor, whose versions spell the Leader "ldr" or "LDR".
    assertEquals("MARC LDR/06", column.getLabelAlias().replace("ldr", "LDR"));
    assertInstanceOf(MarcType.class, column.getDataType());
    assertEquals("lower(:value)", column.getValueFunction());
    assertEquals("marc.p_06", column.getFilterValueGetter());
    assertSqlEquals("""
      (
        SELECT COALESCE(jsonb_agg(replace(marc.p_06, '#', '\\')) FILTER (WHERE marc.p_06 <> ''), '[]'::jsonb)
        FROM diku_mod_fqm_manager.src_srs_marc_indexers_leader marc
        WHERE marc.marc_id = "record_lb".id
      )
      """, column.getValueGetter());
  }

  @Test
  void shouldResolveLeaderPositionsAlignedWithStoredColumns() {
    assertEquals("marc.p_05", leaderFilterValueGetter("marc_ldr_p05"));
    assertEquals("marc.p_11", leaderFilterValueGetter("marc_ldr_p11"));
    assertEquals("marc.p_17", leaderFilterValueGetter("marc_ldr_p17"));
    assertEquals("marc.p_22", leaderFilterValueGetter("marc_ldr_p22"));
    assertEquals("marc.p_00_04", leaderFilterValueGetter("marc_ldr_p00_04"));
    assertEquals("marc.p_12_16", leaderFilterValueGetter("marc_ldr_p12_16"));
  }

  @Test
  void shouldResolveUnalignedLeaderRangesBySubstring() {
    String concatenated = "marc.p_00_04 || marc.p_05 || marc.p_06 || marc.p_07 || marc.p_08 || marc.p_09 || "
      + "marc.p_10 || marc.p_11 || marc.p_12_16 || marc.p_17 || marc.p_18 || marc.p_19 || marc.p_20 || "
      + "marc.p_21 || marc.p_22";

    // Range crossing column boundaries.
    assertEquals("substring(%s from 6 for 3)".formatted(concatenated), leaderFilterValueGetter("marc_ldr_p05_07"));
    // Range crossing into a grouped column.
    assertEquals("substring(%s from 11 for 5)".formatted(concatenated), leaderFilterValueGetter("marc_ldr_p10_14"));
    // Single position within a grouped column.
    assertEquals("substring(%s from 1 for 1)".formatted(concatenated), leaderFilterValueGetter("marc_ldr_p00"));
  }

  @Test
  void shouldShowBlanksAsBackslashesInLeaderRangeColumns() {
    String valueGetter = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_ldr_p05_07", "diku")
      .orElseThrow()
      .getValueGetter();

    assertTrue(valueGetter.contains("jsonb_agg(replace(substring(marc.p_00_04 || marc.p_05 ||"));
    assertTrue(valueGetter.contains("from 6 for 3), '#', '\\'))"));
    // Matching still compares the data as stored ('#'), so the stored blank is not translated in the filter.
    assertFalse(leaderFilterValueGetter("marc_ldr_p05_07").contains("replace("));
  }

  @Test
  void shouldTreatLeaderPositionsEndingPast22AsEmpty() {
    for (String fieldName : List.of("marc_ldr_p23", "marc_ldr_p99", "marc_ldr_p22_23", "marc_ldr_p20_25")) {
      EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of(fieldName), "diku");
      MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, fieldName).orElseThrow();
      String valueGetter = MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), fieldName, "diku")
        .orElseThrow()
        .getValueGetter();

      assertEquals("marc.marc_id = " + MARC_RECORD_ID_GETTER + " and '' <> ''", context.whereClause(), fieldName);
      assertTrue(valueGetter.contains("FILTER (WHERE '' <> ''), '[]'::jsonb)"), fieldName);
    }
  }

  @Test
  void shouldRejectPositionQueriesOnNonSupportedControlFields() {
    EntityType entityType = entityTypeWithMarcSupport();
    // 001-005 and 009 parse as control fields (00x prefix) but byte-position access is only supported for 006-008.
    for (String fieldName : List.of("marc_001_p00", "marc_003_p02", "marc_005_p00", "marc_009_p00")) {
      assertThrows(InvalidFqlException.class,
        () -> MarcSqlFactory.createSyntheticColumn(entityType, fieldName, "diku"),
        "Expected rejection for " + fieldName);
    }
  }

  @Test
  void shouldBuildLeaderQueryContext() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_ldr_p17"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_ldr_p17").orElseThrow();

    assertEquals("diku_mod_fqm_manager.src_srs_marc_indexers_leader", context.tableName());
    assertEquals("marc.p_17", context.filterValueGetter());
    // One leader row per record: correlate on marc_id only, with no field_no/indicator/subfield predicates.
    assertEquals("marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.p_17 <> ''", context.whereClause());
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers_leader marc where marc.marc_id = "
        + MARC_RECORD_ID_GETTER + " and marc.p_17 <> '' and marc.p_17 = {0})",
      context.existsClause("=", true)
    );
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers_leader marc where marc.marc_id = "
        + MARC_RECORD_ID_GETTER + " and marc.p_17 <> '' and marc.p_17 is not null and marc.p_17 <> '')",
      context.presenceClause()
    );
  }

  @Test
  void shouldCreateSourcePrefixedLeaderSyntheticColumn() {
    EntityTypeColumn column = MarcSqlFactory.createSyntheticColumn(
      compositeEntityTypeWithMarcSupport(), "marc_authority.marc_ldr_p06", "diku").orElseThrow();

    assertEquals("marc_authority.marc_ldr_p06", column.getName());
    assertEquals("MARC LDR/06", column.getLabelAlias().replace("ldr", "LDR"));
    assertTrue(column.getValueGetter().contains("diku_mod_fqm_manager.src_srs_marc_indexers_leader marc"));
    assertTrue(column.getValueGetter().contains("marc.marc_id = " + MARC_AUTHORITY_ID_GETTER));
  }

  // ---- Control-field (006/007/008) positions ------------------------------------------------------------

  @Test
  void shouldCreateControlFieldSinglePositionSyntheticColumn() {
    EntityTypeColumn column =
      MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_008_p06", "diku").orElseThrow();

    assertEquals("marc_008_p06", column.getName());
    assertInstanceOf(MarcType.class, column.getDataType());
    assertEquals("lower(:value)", column.getValueFunction());
    // Compared against the data as stored: a blank is a real space, not '#'.
    assertEquals("lower(substring(marc.value from 7 for 1))", column.getFilterValueGetter());
    // Results show a backslash for each stored space. Only occurrences that reach the position contribute.
    assertSqlEquals("""
      (
        SELECT COALESCE(jsonb_agg(replace(lower(substring(marc.value from 7 for 1)), ' ', '\\') ORDER BY marc.value), '[]'::jsonb)
        FROM diku_mod_fqm_manager.src_srs_marc_indexers marc
        WHERE marc.marc_id = "record_lb".id
          AND marc.field_no = '008'
          AND length(marc.value) >= 7
      )
      """, column.getValueGetter());
  }

  @Test
  void shouldCreateControlFieldRangeSyntheticColumn() {
    EntityTypeColumn column =
      MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_008_p35_37", "diku").orElseThrow();

    assertEquals("lower(substring(marc.value from 36 for 3))", column.getFilterValueGetter());
    // The whole range has to exist (positions 35-37 need a length of at least 38), otherwise it counts as empty.
    assertSqlEquals("""
      (
        SELECT COALESCE(jsonb_agg(replace(lower(substring(marc.value from 36 for 3)), ' ', '\\') ORDER BY marc.value), '[]'::jsonb)
        FROM diku_mod_fqm_manager.src_srs_marc_indexers marc
        WHERE marc.marc_id = "record_lb".id
          AND marc.field_no = '008'
          AND length(marc.value) >= 38
      )
      """, column.getValueGetter());
  }

  @Test
  void shouldNotFilterOutNullsOrCollapseValuesInControlFieldPositionColumn() {
    // The length condition already excludes null values, and every occurrence keeps its own entry (no DISTINCT) so
    // repeated 006/007 fields line up across position columns.
    for (String fieldName : List.of("marc_006_p00", "marc_007_p00_01", "marc_008_p06")) {
      String valueGetter =
        MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), fieldName, "diku").orElseThrow().getValueGetter();

      assertFalse(valueGetter.contains("DISTINCT"), fieldName + " must not use DISTINCT");
      assertFalse(valueGetter.contains("IS NOT NULL"), fieldName + " must not filter on IS NOT NULL");
      assertTrue(valueGetter.contains("ORDER BY marc.value"), fieldName + " must be ordered by the whole field value");
    }
  }

  @Test
  void shouldCreateControlField006And007PositionColumns() {
    EntityType entityType = entityTypeWithMarcSupport();

    EntityTypeColumn col006 = MarcSqlFactory.createSyntheticColumn(entityType, "marc_006_p00", "diku").orElseThrow();
    assertTrue(col006.getValueGetter().contains("marc.field_no = '006'"));
    assertTrue(col006.getValueGetter().contains("length(marc.value) >= 1"));
    assertEquals("lower(substring(marc.value from 1 for 1))", col006.getFilterValueGetter());

    EntityTypeColumn col007 = MarcSqlFactory.createSyntheticColumn(entityType, "marc_007_p00_01", "diku").orElseThrow();
    assertTrue(col007.getValueGetter().contains("marc.field_no = '007'"));
    assertTrue(col007.getValueGetter().contains("length(marc.value) >= 2"));
    assertEquals("lower(substring(marc.value from 1 for 2))", col007.getFilterValueGetter());
  }

  @Test
  void shouldAcceptControlFieldPositionsBeyondFieldLength() {
    // No per-tag position maximum: marc_008_p45 must be accepted even though 008 is 40 chars. A record whose 008
    // stops before position 45 has no value there: [] in results and "is empty" in queries.
    EntityTypeColumn column =
      MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_008_p45", "diku").orElseThrow();

    assertEquals("lower(substring(marc.value from 46 for 1))", column.getFilterValueGetter());
    assertTrue(column.getValueGetter().contains("length(marc.value) >= 46"));
  }

  @Test
  void shouldBuildControlFieldPositionQueryContext() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_008_p06"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_008_p06").orElseThrow();

    assertEquals("diku_mod_fqm_manager.src_srs_marc_indexers", context.tableName());
    assertEquals("lower(substring(marc.value from 7 for 1))", context.filterValueGetter());
    // Field_no constrains to the correct control field and the length condition requires the position to exist;
    // no indicator or subfield predicates.
    assertEquals(
      "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '008' and length(marc.value) >= 7",
      context.whereClause()
    );
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers marc where marc.marc_id = "
        + MARC_RECORD_ID_GETTER + " and marc.field_no = '008' and length(marc.value) >= 7 and "
        + "lower(substring(marc.value from 7 for 1)) = {0})",
      context.existsClause("=", true)
    );
    assertEquals(
      "exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers marc where marc.marc_id = "
        + MARC_RECORD_ID_GETTER + " and marc.field_no = '008' and length(marc.value) >= 7 and "
        + "lower(substring(marc.value from 7 for 1)) is not null and "
        + "lower(substring(marc.value from 7 for 1)) <> '')",
      context.presenceClause()
    );
  }

  @Test
  void shouldRequireTheWholeRangeToExistInControlFieldQueryContext() {
    EntityType entityType = MarcSqlFactory.addSyntheticColumns(entityTypeWithMarcSupport(), List.of("marc_008_p35_37"), "diku");

    MarcQueryContext context = MarcSqlFactory.createQueryContext(entityType, "marc_008_p35_37").orElseThrow();

    // A 36-character 008 stops one byte short of position 37, so it has no value for the range at all.
    assertEquals(
      "marc.marc_id = " + MARC_RECORD_ID_GETTER + " and marc.field_no = '008' and length(marc.value) >= 38",
      context.whereClause()
    );
  }

  // ---- Whole 006/007/008 values ------------------------------------------------------------------------------

  @Test
  void shouldShowBlanksAsBackslashesInWholeControlFieldColumns() {
    for (String tag : List.of("006", "007", "008")) {
      EntityTypeColumn column =
        MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), "marc_" + tag, "diku").orElseThrow();

      assertEquals("lower(marc.value)", column.getFilterValueGetter());
      assertSqlEquals("""
        (
          SELECT COALESCE(jsonb_agg(replace(marc.value, ' ', '\\')) FILTER (WHERE marc.value IS NOT NULL), '[]'::jsonb)
          FROM diku_mod_fqm_manager.src_srs_marc_indexers marc
          WHERE marc.marc_id = "record_lb".id
            AND marc.field_no = '%s'
        )
        """.formatted(tag), column.getValueGetter());
    }
  }

  @Test
  void shouldLeaveOtherWholeAndDataFieldColumnsUntouched() {
    // A space is a space and a backslash is a backslash outside the leader, 006/007/008 and indicators.
    for (String fieldName : List.of("marc_001", "marc_005", "marc_245", "marc_245_a", "marc_245_ind1_1_a")) {
      String valueGetter =
        MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), fieldName, "diku").orElseThrow().getValueGetter();

      assertFalse(valueGetter.contains("replace("), fieldName + " must not translate blanks");
    }
  }

  @Test
  void shouldAddMixedLeaderAndControlFieldPositionColumns() {
    EntityType entityType = entityTypeWithMarcSupport();
    List<String> fieldNames = List.of("marc_ldr_p06", "marc_008_p06");

    EntityType result = MarcSqlFactory.addSyntheticColumns(entityType, fieldNames, "diku");

    assertTrue(result.getColumns().stream().anyMatch(c -> c.getName().equals("marc_ldr_p06")));
    assertTrue(result.getColumns().stream().anyMatch(c -> c.getName().equals("marc_008_p06")));
  }

  @Test
  void shouldIgnoreControlFieldPositionsWithoutMarcPlaceholder() {
    EntityType entityType = new EntityType().columns(List.of());

    assertEquals(Optional.empty(), MarcSqlFactory.createSyntheticColumn(entityType, "marc_008_p06", "diku"));
  }

  private static String leaderFilterValueGetter(String fieldName) {
    return MarcSqlFactory.createSyntheticColumn(entityTypeWithMarcSupport(), fieldName, "diku")
      .orElseThrow()
      .getFilterValueGetter();
  }

  // ---- Fixtures --------------------------------------------------------------------------------------------

  private static EntityType entityTypeWithMarcSupport() {
    return new EntityType()
      .id(UUID.randomUUID().toString())
      .name("simple_srs_record")
      .columns(List.of(
        new EntityTypeColumn()
          .name("matched_id")
          .dataType(new EntityDataType().dataType("rangedUUIDType"))
          .valueGetter(MARC_RECORD_ID_GETTER),
        new EntityTypeColumn()
          .name("marc")
          .dataType(new MarcType().dataType("marcType"))
          .valueGetter(MARC_RECORD_ID_GETTER)
      ));
  }

  // Composite entity type declaring two MARC sources, each with its own source-prefixed placeholder + getter.
  private static EntityType compositeEntityTypeWithMarcSupport() {
    return new EntityType()
      .id(UUID.randomUUID().toString())
      .name("composite_instance_srs_bib")
      .columns(List.of(
        new EntityTypeColumn()
          .name("marc_bib.marc")
          .dataType(new MarcType().dataType("marcType"))
          .valueGetter(MARC_BIB_ID_GETTER),
        new EntityTypeColumn()
          .name("marc_authority.marc")
          .dataType(new MarcType().dataType("marcType"))
          .valueGetter(MARC_AUTHORITY_ID_GETTER)
      ));
  }

  private static EntityType entityTypeForContext(String placeholderValueGetter, String syntheticValueGetter) {
    EntityTypeColumn placeholder = new EntityTypeColumn().name("marc").dataType(new MarcType().dataType("marcType"));
    if (placeholderValueGetter != null) {
      placeholder.valueGetter(placeholderValueGetter);
    }
    EntityTypeColumn synthetic = new EntityTypeColumn().name("marc_245_a").dataType(new MarcType().dataType("marcType"));
    if (syntheticValueGetter != null) {
      synthetic.valueGetter(syntheticValueGetter);
    }
    return new EntityType()
      .id(UUID.randomUUID().toString())
      .name("context-fixture")
      .columns(List.of(placeholder, synthetic));
  }

  private static String expectedSubfieldValueGetter(String tenantId, String tag, String subfield) {
    return """
      (
        SELECT COALESCE(jsonb_agg(marc.value) FILTER (WHERE marc.value IS NOT NULL), '[]'::jsonb)
        FROM %s_mod_fqm_manager.src_srs_marc_indexers marc
        WHERE marc.marc_id = "record_lb".id
          AND marc.field_no = '%s'
          AND marc.subfield_no = '%s'
      )
      """.formatted(tenantId, tag, subfield).trim();
  }

  private static void assertSqlEquals(String expected, String actual) {
    assertEquals(normalizeSql(expected), normalizeSql(actual));
  }

  private static String normalizeSql(String sql) {
    return sql.trim().replaceAll("\\s+", " ");
  }
}
