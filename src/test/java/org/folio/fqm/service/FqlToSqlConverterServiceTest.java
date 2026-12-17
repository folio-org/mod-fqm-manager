package org.folio.fqm.service;

import org.folio.fql.service.FqlService;
import org.folio.fqm.exception.FieldNotFoundException;
import org.folio.fqm.exception.InvalidFqlException;
import org.folio.fqm.utils.MarcSqlFactory;
import org.folio.querytool.domain.dto.ArrayType;
import org.folio.querytool.domain.dto.DateTimeType;
import org.folio.querytool.domain.dto.DateType;
import org.folio.querytool.domain.dto.EntityDataType;
import org.folio.querytool.domain.dto.EntityType;
import org.folio.querytool.domain.dto.EntityTypeColumn;
import org.folio.querytool.domain.dto.JsonbArrayType;
import org.folio.querytool.domain.dto.MarcType;
import org.folio.querytool.domain.dto.NestedObjectProperty;
import org.folio.querytool.domain.dto.NumberType;
import org.folio.querytool.domain.dto.ObjectType;
import org.folio.querytool.domain.dto.StringType;
import org.jooq.Condition;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.folio.fqm.service.FqlToSqlConverterService.UUID_REGEX;
import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.array;
import static org.jooq.impl.DSL.arrayOverlap;
import static org.jooq.impl.DSL.cardinality;
import static org.jooq.impl.DSL.cast;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.falseCondition;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.not;
import static org.jooq.impl.DSL.or;
import static org.jooq.impl.DSL.param;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.unnest;
import static org.jooq.impl.DSL.val;
import static org.jooq.impl.DSL.trueCondition;
import static org.junit.jupiter.api.Assertions.*;

class FqlToSqlConverterServiceTest {

  private FqlToSqlConverterService fqlToSqlConverter;
  private EntityType entityType;

  @BeforeEach
  void setup() {
    fqlToSqlConverter = new FqlToSqlConverterService(new FqlService());
    entityType = new EntityType()
      .sources(List.of())
      .columns(
        List.of(
          new EntityTypeColumn().name("field1").dataType(new EntityDataType().dataType("stringType")),
          new EntityTypeColumn().name("field2").dataType(new EntityDataType().dataType("booleanType")),
          new EntityTypeColumn().name("field3").dataType(new EntityDataType().dataType("stringType")),
          new EntityTypeColumn().name("field4").dataType(new DateTimeType().dataType("dateTimeType")),
          new EntityTypeColumn().name("field5").dataType(new EntityDataType().dataType("integerType")),
          new EntityTypeColumn().name("field6").dataType(new DateType().dataType("dateType")),
          new EntityTypeColumn().name("rangedUUIDField").dataType(new EntityDataType().dataType("rangedUUIDType")),
          new EntityTypeColumn().name("stringUUIDField").dataType(new EntityDataType().dataType("stringUUIDType")),
          new EntityTypeColumn().name("openUUIDField").dataType(new EntityDataType().dataType("openUUIDType")),
          new EntityTypeColumn().name("validatedField").dataType(new EntityDataType().dataType("rangedUUIDType")).validated(true),
          new EntityTypeColumn().name("booleanDefaultValue").dataType(new EntityDataType().dataType("booleanType")).defaultValue(false),
          new EntityTypeColumn().name("numberDefaultValue").dataType(new EntityDataType().dataType("numberType")).defaultValue(10),
          new EntityTypeColumn().name("stringDefaultValue").dataType(new EntityDataType().dataType("stringType")).defaultValue("default"),
          new EntityTypeColumn().name("arrayField").dataType(new ArrayType().dataType("arrayType").itemDataType(new NumberType().dataType("numberType"))),
          new EntityTypeColumn().name("jsonbArrayField").dataType(new EntityDataType().dataType("jsonbArrayType")),
          new EntityTypeColumn().name("stringArrayField").dataType(new ArrayType().dataType("arrayType").itemDataType(
            new ObjectType().dataType("objectType").properties(List.of(
              new NestedObjectProperty().name("stringSubField").dataType(new StringType().dataType("stringType"))
            ))
          )),
          new EntityTypeColumn().name("jsonbStringArray").dataType(new JsonbArrayType().dataType("jsonbArrayType").itemDataType(new StringType().dataType("stringType"))),
          new EntityTypeColumn().name("jsonbArrayFieldWithValueFunction")
            .dataType(new EntityDataType().dataType("jsonbArrayType"))
            .valueGetter("valueGetter")
            .filterValueGetter("foo(valueGetter)")
            .valueFunction("lower(:value)"),
          new EntityTypeColumn().name("arrayFieldWithValueFunction")
            .dataType(new EntityDataType().dataType("arrayType"))
            .valueGetter("valueGetter")
            .filterValueGetter("foo(valueGetter)")
            .valueFunction("foo(:value)"),
          new EntityTypeColumn().name("fieldWithFilterValueGetter")
            .dataType(new EntityDataType().dataType("stringType"))
            .filterValueGetter("thisIsAFilterValueGetter"),
          new EntityTypeColumn().name("fieldWithFilterValueGetterAndValueFunction")
            .dataType(new EntityDataType().dataType("stringType"))
            .filterValueGetter("thisIsAFilterValueGetter")
            .valueFunction("lower(:value)"),
          new EntityTypeColumn().name("fieldWithAValueFunction")
            .dataType(new EntityDataType().dataType("stringType"))
            .valueFunction("upper(:value)"),
          new EntityTypeColumn().name("marc")
            .dataType(new MarcType().dataType("marcType"))
            .valueGetter("\"record_lb\".id"),
          new EntityTypeColumn().name("nested")
            .dataType(new ArrayType().dataType("arrayType")
              .itemDataType(new ObjectType().dataType("objectType")
                .properties(List.of(
                  new NestedObjectProperty().name("string").dataType(new EntityDataType().dataType("stringType")).valueGetter("nestStr"),
                  new NestedObjectProperty().name("ruuid").dataType(new EntityDataType().dataType("rangedUUIDType")).valueGetter("nestRUuid"),
                  new NestedObjectProperty().name("ouuid").dataType(new EntityDataType().dataType("openUUIDType")).valueGetter("nestOUuid")
                ))))
        )
      );
    entityType = MarcSqlFactory.addSyntheticColumns(entityType,
      List.of("marc_245_a", "marc_245", "marc_245_ind1", "marc_245_ind1_7_a", "marc_245_ind1_blank_a",
        "marc_245_ind1_1_ind2_2_a", "marc_245_ind1_1_ind2", "marc_245_ind2_1_ind1", "marc_ldr_p06", "marc_ldr_p00_04",
        "marc_ldr_p05_07", "marc_008_p06", "marc_008_p35_37", "marc_008_p11_14", "marc_006_p00", "marc_ldr_p17",
        "marc_008", "marc_006", "marc_007", "marc_001", "marc_245_ind2", "marc_008_p00_39"), "diku");
  }

  static Condition trueCondition = trueCondition();
  private static final Condition exists = null;

  static List<Arguments> jooqConditionsSource() {
    // list of fqlCondition, expectedCondition
    return Arrays.asList(
      Arguments.of(
        "equals string",
        """
          {"field1": {"$eq": "some value"}}""",
        field("field1").equalIgnoreCase("some value")
      ),
      Arguments.of(
        "equals string (long)",
        """
          {"field1": {"$eq": "this string contains more than 32 characters."}}""",
        field("field1").equalIgnoreCase("this string contains more than 32 characters.")
      ),
      Arguments.of(
        "equals numeric",
        """
          {"field5": {"$eq": 10}}""",
        field("field5").equal(10)
      ),
      Arguments.of(
        "equals boolean",
        """
          {"field2": {"$eq": true}}""",
        field("field2").equal(true)
      ),
      Arguments.of(
        "equals date-time (no time component)",
        """
          {"field4": {"$eq": "2023-06-02"}}""",
        field("field4").greaterOrEqual("2023-06-02T00:00:00.000")
          .and(field("field4").lessThan("2023-06-03T00:00:00.000"))
      ),
      Arguments.of(
        "equals date-time (with time component)",
        """
          {"field4": {"$eq": "2024-09-13T04:00:00.000"}}""",
        field("field4").greaterOrEqual("2024-09-13T04:00:00.000")
          .and(field("field4").lessThan("2024-09-14T04:00:00.000"))
      ),
      Arguments.of(
        "equals date",
        """
          {"field6": {"$eq": "2023-06-02"}}""",
        field("field6").eq("2023-06-02")
      ),
      Arguments.of(
        "equals ranged UUID",
        """
          {"rangedUUIDField": {"$eq": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        cast(field("rangedUUIDField"), UUID.class).eq(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class))
      ),
      Arguments.of(
        "equals invalid ranged UUID",
        "{\"rangedUUIDField\": {\"$eq\": \"invalid-uuid\"}}",
        cast(field("rangedUUIDField"), UUID.class).eq(cast(null, UUID.class))
      ),
      Arguments.of(
        "not equals invalid ranged UUID",
        "{\"rangedUUIDField\": {\"$ne\": \"invalid-uuid\"}}",
        trueCondition.or(field("rangedUUIDField").isNull())
      ),
      Arguments.of(
        "equals invalid open UUID",
        "{\"openUUIDField\": {\"$eq\": \"invalid-uuid\"}}",
        cast(field("openUUIDField"), UUID.class).eq(cast(null, UUID.class))
      ),
      Arguments.of(
        "not equals invalid open UUID",
        "{\"openUUIDField\": {\"$ne\": \"invalid-uuid\"}}",
        trueCondition.or(field("openUUIDField").isNull())
      ),
      Arguments.of(
        "equals open UUID",
        """
          {"openUUIDField": {"$eq": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        cast(field("openUUIDField"), UUID.class).eq(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class))
      ),
      Arguments.of(
        "equals string UUID",
        """
          {"stringUUIDField": {"$eq": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        cast(field("stringUUIDField"), String.class).equalIgnoreCase("69939c9a-aa96-440a-a873-3b48f3f4f608")
      ),
      Arguments.of(
        "equals array string",
        """
          {"arrayField": {"$eq": "value1"}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value1"), String[].class))
      ),
      Arguments.of(
        "equals array numeric",
        """
          {"arrayField": {"$eq": 123}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(123), String[].class))
      ),
      Arguments.of(
        "equals array boolean",
        """
          {"arrayField": {"$eq": true}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(true), String[].class))
      ),
      Arguments.of(
        "equals jsonb array string",
        """
          {"jsonbArrayField": {"$eq": "value1"}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1"))
      ),
      Arguments.of(
        "equals jsonb array numeric",
        """
          {"jsonbArrayField": {"$eq": 123}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(123))
      ),
      Arguments.of(
        "equals jsonb array boolean",
        """
          {"jsonbArrayField": {"$eq": false}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(false))
      ),
      Arguments.of(
        "equals array string with special characters",
        """
          {"arrayField": {"$eq": "value with spaces & special chars!"}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value with spaces & special chars!"), String[].class))
      ),
      Arguments.of(
        "equals jsonb array string with special characters",
        """
          {"jsonbArrayField": {"$eq": "value with spaces & special chars!"}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value with spaces & special chars!"))
      ),
      Arguments.of(
        "equals jsonb array string with double quotes",
        """
          {"jsonbArrayField": {"$eq": "value with \\"double\\" quotes"}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value with \"double\" quotes"))
      ),
      Arguments.of(
        "equals array empty string",
        """
          {"arrayField": {"$eq": ""}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(""), String[].class))
      ),
      Arguments.of(
        "equals jsonb array empty string",
        """
          {"jsonbArrayField": {"$eq": ""}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(""))
      ),
      Arguments.of(
        "equals jsonb array with value function",
        """
          {"jsonbArrayFieldWithValueFunction": {"$eq": "French"}}""",
        DSL.condition("{0} @> jsonb_build_array({1}::text)", field("foo(valueGetter)").cast(JSONB.class), field("lower(:value)", String.class, param("value", "French")))
      ),
      Arguments.of(
        "not equals string",
        """
          {"field1": {"$ne": "some value"}}""",
        field("field1").notEqualIgnoreCase("some value").or(field("field1").isNull())
      ),
      Arguments.of(
        "not equals string UUID",
        """
          {"stringUUIDField": {"$ne": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        cast(field("stringUUIDField"), String.class).notEqualIgnoreCase("69939c9a-aa96-440a-a873-3b48f3f4f608").or(field("stringUUIDField").isNull())
      ),
      Arguments.of(
        "not equals numeric",
        """
          {"field5": {"$ne": 10}}""",
        field("field5").notEqual(10).or(field("field5").isNull())
      ),
      Arguments.of(
        "not equals boolean",
        """
          {"field2": {"$ne": true}}""",
        field("field2").notEqual(true).or(field("field2").isNull())
      ),
      Arguments.of(
        "not equals date-time (no time component)",
        """
          {"field4": {"$ne": "2023-06-02"}}""",
        field("field4").greaterOrEqual("2023-06-03T00:00:00.000")
          .or(field("field4").lessThan("2023-06-02T00:00:00.000"))
          .or(field("field4").isNull())
      ),
      Arguments.of(
        "not equals date-time (with time component)",
        """
          {"field4": {"$ne": "2023-06-02T04:00:00.000"}}""",
        field("field4").greaterOrEqual("2023-06-03T04:00:00.000")
          .or(field("field4").lessThan("2023-06-02T04:00:00.000"))
          .or(field("field4").isNull())
      ),
      Arguments.of(
        "not equals date",
        """
          {"field6": {"$ne": "2023-06-02"}}""",
        field("field6").ne("2023-06-02").or(field("field6").isNull())
      ),
      Arguments.of(
        "not equals ranged UUID",
        """
          {"rangedUUIDField": {"$ne": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        cast(field("rangedUUIDField"), UUID.class).ne(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class)).or(field("rangedUUIDField").isNull())
      ),
      Arguments.of(
        "not equals open UUID",
        """
          {"openUUIDField": {"$ne": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        cast(field("openUUIDField"), UUID.class).ne(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class)).or(field("openUUIDField").isNull())
      ),
      Arguments.of(
        "not equals array string",
        """
          {"arrayField": {"$ne": "value1"}}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value1"), String[].class))).or(field("arrayField").isNull())
      ),
      Arguments.of(
        "not equals array numeric",
        """
          {"arrayField": {"$ne": 123}}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(123), String[].class))).or(field("arrayField").isNull())
      ),
      Arguments.of(
        "not equals array boolean",
        """
          {"arrayField": {"$ne": true}}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(true), String[].class))).or(field("arrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array string",
        """
          {"jsonbArrayField": {"$ne": "value1"}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")).or(field("jsonbArrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array numeric",
        """
          {"jsonbArrayField": {"$ne": 123}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val(123)).or(field("jsonbArrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array boolean",
        """
          {"jsonbArrayField": {"$ne": false}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val(false)).or(field("jsonbArrayField").isNull())
      ),
      Arguments.of(
        "not equals array string with special characters",
        """
          {"arrayField": {"$ne": "value with spaces & special chars!"}}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value with spaces & special chars!"), String[].class))).or(field("arrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array string with special characters",
        """
          {"jsonbArrayField": {"$ne": "value with spaces & special chars!"}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value with spaces & special chars!")).or(field("jsonbArrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array string with double quotes",
        """
          {"jsonbArrayField": {"$ne": "value with \\"double\\" quotes"}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value with \"double\" quotes")).or(field("jsonbArrayField").isNull())
      ),
      Arguments.of(
        "not equals array empty string",
        """
          {"arrayField": {"$ne": ""}}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(""), String[].class))).or(field("arrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array empty string",
        """
          {"jsonbArrayField": {"$ne": ""}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("")).or(field("jsonbArrayField").isNull())
      ),
      Arguments.of(
        "not equals jsonb array with value function",
        """
          {"jsonbArrayFieldWithValueFunction": {"$ne": "French"}}""",
        DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("foo(valueGetter)").cast(JSONB.class), field("lower(:value)", String.class, param("value", "French"))).or(field("foo(valueGetter)").isNull())
      ),
      Arguments.of(
        "greater than string",
        """
          {"field1": {"$gt": "some value"}}""",
        field("field1").greaterThan("some value")
      ),
      Arguments.of(
        "greater than numeric",
        """
          {"field1": {"$gt": 10}}""",
        field("field1").greaterThan(10)
      ),
      Arguments.of(
        "greater than date-time (no time component)",
        """
          {"field4": {"$gt": "2023-06-02"}}""",
        field("field4").greaterOrEqual("2023-06-03T00:00:00.000")
      ),
      Arguments.of(
        "greater than date-time (with time component)",
        """
          {"field4": {"$gt": "2023-06-02T04:00:00.000"}}""",
        field("field4").greaterOrEqual("2023-06-03T04:00:00.000")
      ),
      Arguments.of(
        "greater than date",
        """
          {"field6": {"$gt": "2023-06-02"}}""",
        field("field6").greaterThan("2023-06-02")
      ),
      Arguments.of(
        "greater than or equal to string",
        """
          {"field1": {"$gte": "some value"}}""",
        field("field1").greaterOrEqual("some value")
      ),
      Arguments.of(
        "greater than or equal to numeric",
        """
          {"field1": {"$gte": 10}}""",
        field("field1").greaterOrEqual(10)
      ),
      Arguments.of(
        "greater than or equal to date-time (no time component)",
        """
          {"field4": {"$gte": "2023-06-02"}}""",
        field("field4").greaterOrEqual("2023-06-02T00:00:00.000")
      ),
      Arguments.of(
        "greater than or equal to date-time (with time component)",
        """
          {"field4": {"$gte": "2023-06-02T05:30:00.000"}}""",
        field("field4").greaterOrEqual("2023-06-02T05:30:00.000")
      ),
      Arguments.of(
        "greater than or equal to date",
        """
          {"field6": {"$gte": "2023-06-02"}}""",
        field("field6").greaterOrEqual("2023-06-02")
      ),
      Arguments.of(
        "less than string",
        """
          {"field1": {"$lt": "some value"}}""",
        field("field1").lessThan("some value")
      ),
      Arguments.of(
        "less than numeric",
        """
          {"field1": {"$lt": 10}}""",
        field("field1").lessThan(10)
      ),
      Arguments.of(
        "less than date-time (no time component)",
        """
          {"field4": {"$lt": "2023-06-02"}}""",
        field("field4").lessThan("2023-06-02T00:00:00.000")
      ),
      Arguments.of(
        "less than date-time (with time component)",
        """
          {"field4": {"$lt": "2023-06-02T06:00:00.000"}}""",
        field("field4").lessThan("2023-06-02T06:00:00.000")
      ),
      Arguments.of(
        "less than date",
        """
          {"field6": {"$lt": "2023-06-02"}}""",
        field("field6").lessThan("2023-06-02")
      ),
      Arguments.of(
        "less than or equal to string",
        """
          {"field1": {"$lte": "some value"}}""",
        field("field1").lessOrEqual("some value")
      ),
      Arguments.of(
        "less than or equal to numeric",
        """
          {"field1": {"$lte": 10}}""",
        field("field1").lessOrEqual(10)
      ),
      Arguments.of(
        "less than or equal to date-time (no time component)",
        """
          {"field4": {"$lte": "2023-06-02"}}""",
        field("field4").lessThan("2023-06-03T00:00:00.000")
      ),
      Arguments.of(
        "less than or equal to date-time (with time component)",
        """
          {"field4": {"$lte": "2023-06-02T07:00:00.000"}}""",
        field("field4").lessThan("2023-06-03T07:00:00.000")
      ),
      Arguments.of(
        "less than or equal to date",
        """
          {"field6": {"$lte": "2023-06-02"}}""",
        field("field6").lessOrEqual("2023-06-02")
      ),
      Arguments.of(
        "regex",
        """
          {"field1": {"$regex": "some_text"}}""",
        condition("{0} ~* {1}", field("field1"), val("some_text"))
      ),
      Arguments.of(
        "regex array string",
        """
          {"arrayField": {"$regex": "value1"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ~* {1})", field("arrayField"), "value1")
      ),
      Arguments.of(
        "regex jsonb array string",
        """
          {"jsonbArrayField": {"$regex": "value1"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ~* {1})", field("jsonbArrayField").cast(JSONB.class), "value1")
      ),
      Arguments.of(
        "regex",
        """
          {"fieldWithAValueFunction": {"$regex": "some_text"}}""",
        condition("{0} ~* {1}", field("fieldWithAValueFunction"), field("upper(:value)", String.class, param("value", "some_text")))
      ),
      Arguments.of(
        "starts_with",
        """
          {"field1": {"$starts_with": "prefix"}}""",
        field("field1").startsWithIgnoreCase("prefix")
      ),
      Arguments.of(
        "contains",
        """
          {"field1": {"$contains": "substring"}}""",
        field("field1").containsIgnoreCase("substring")
      ),
      Arguments.of(
        "in list",
        """
          {"field1": {"$in": ["value1", 2, true]}}""",
        or(
          field("field1").equalIgnoreCase("value1"),
          field("field1").eq(2),
          field("field1").eq(true)
        )
      ),
      Arguments.of(
        "in list of invalid open UUID",
        """
          {"openUUIDField": {"$in": ["invalid-uuid", "invalid-uuid-2"]}}""",
        cast(field("openUUIDField"), UUID.class)
          .eq(cast(null, UUID.class))
          .or(cast(field("openUUIDField"), UUID.class).eq(cast(null, UUID.class)))
      ),
      Arguments.of(
        "in list of invalid ranged UUID",
        """
          {"rangedUUIDField": {"$in": ["invalid-uuid", "invalid-uuid-2"]}}""",
        cast(field("rangedUUIDField"), UUID.class)
          .eq(cast(null, UUID.class))
          .or(cast(field("rangedUUIDField"), UUID.class).eq(cast(null, UUID.class)))
      ),
      Arguments.of(
        "not in list of invalid open UUID",
        """
          {"openUUIDField": {"$nin": ["invalid-uuid", "invalid-uuid-2"]}}""",
        or(
          trueCondition().and(trueCondition()),
          field("openUUIDField").isNull()
        )
      ),
      Arguments.of(
        "not in list of invalid ranged UUID",
        """
          {"rangedUUIDField": {"$nin": ["invalid-uuid", "invalid-uuid-2"]}}""",
        or(
          trueCondition().and(trueCondition()),
          field("rangedUUIDField").isNull()
        )
      ),
      Arguments.of(
        "in list of partially invalid ranged UUID",
        """
          {"rangedUUIDField": {"$in": ["69939c9a-aa96-440a-a873-3b48f3f4f608", "invalid-uuid-2"]}}""",
        cast(field("rangedUUIDField"), UUID.class).eq(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class))
          .or(cast(field("rangedUUIDField"), UUID.class).eq(cast(null, UUID.class)))
      ),
      Arguments.of(
        "in list of partially invalid open UUID",
        """
          {"openUUIDField": {"$in": ["69939c9a-aa96-440a-a873-3b48f3f4f608", "invalid-uuid-2"]}}""",
        cast(field("openUUIDField"), UUID.class).eq(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class))
          .or(cast(field("openUUIDField"), UUID.class).eq(cast(null, UUID.class)))
      ),
      Arguments.of(
        "in list array string",
        """
          {"arrayField": {"$in": ["value1", "value2"]}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value1", "value2"), String[].class))
      ),
      Arguments.of(
        "in list array numeric",
        """
          {"arrayField": {"$in": [123, 456]}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(123, 456), String[].class))
      ),
      Arguments.of(
        "in list array boolean",
        """
          {"arrayField": {"$in": [true, false]}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(true, false), String[].class))
      ),
      Arguments.of(
        "in list jsonb array string",
        """
          {"jsonbArrayField": {"$in": ["value1", "value2"]}}""",
        or(
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")),
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value2"))
        )
      ),
      Arguments.of(
        "in list jsonb array numeric",
        """
          {"jsonbArrayField": {"$in": [123, 456]}}""",
        or(
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(123)),
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(456))
        )
      ),
      Arguments.of(
        "in list jsonb array boolean",
        """
          {"jsonbArrayField": {"$in": [true, false]}}""",
        or(
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(true)),
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val(false))
        )
      ),
      Arguments.of(
        "not in list ranged UUID",
        """
          {"rangedUUIDField": {"$nin": ["69939c9a-aa96-440a-a873-3b48f3f4f608", "69939c9a-aa96-440a-a873-3b48f3f4f602"]}}""",
        or(
          cast(field("rangedUUIDField"), UUID.class).ne(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class)).
            and(cast(field("rangedUUIDField"), UUID.class).ne(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f602")), UUID.class))),
          field("rangedUUIDField").isNull()
        )
      ),
      Arguments.of(
        "not in list open UUID",
        """
          {"openUUIDField": {"$nin": ["69939c9a-aa96-440a-a873-3b48f3f4f608", "invalid-uuid-2"]}}""",
        or(
          cast(field("openUUIDField"), UUID.class).ne(cast(inline(UUID.fromString("69939c9a-aa96-440a-a873-3b48f3f4f608")), UUID.class))
            .and(trueCondition),
          field("openUUIDField").isNull()
        )
      ),
      Arguments.of(
        "validated field",
        """
          {"validatedField": {"$eq": "69939c9a-aa96-440a-a873-3b48f3f4f608"}}""",
        (field("validatedField").isNull().or(field("validatedField").likeRegex(UUID_REGEX))).and(cast(field("validatedField"), UUID.class).eq(cast("69939c9a-aa96-440a-a873-3b48f3f4f608", UUID.class)))
      ),
      Arguments.of(
        "complex condition 1",
        """
          {
            "$and": [
              {"rangedUUIDField": {"$eq": "invalid-uuid-2"}},
              {"field2": {"$eq": true}},
              {"field5": {"$lte": 3}},
              {"field2": {"$in": [false, true]}},
              {"field5": {"$ne": 5}},
              {"field5": {"$gt": 9}},
              {"field3": {"$nin": ["value1", "value2"]}}
            ]
          }""",
        (cast(field("rangedUUIDField"), UUID.class).eq(cast(null, UUID.class)))
          .and(field("field2").eq(true))
          .and(field("field5").lessOrEqual(3))
          .and(
            or(
              field("field2").eq(false),
              field("field2").eq(true)
            )
          )
          .and(field("field5").notEqual(5).or(field("field5").isNull()))
          .and(field("field5").greaterThan(9))
          .and(
            or(
              and(
                field("field3").notEqualIgnoreCase("value1"),
                field("field3").notEqualIgnoreCase("value2")
              ),
              field("field3").isNull()
            )
          )
      ),
      Arguments.of(
        "complex condition 2",
        """
          {
            "$and": [
              {"openUUIDField": {"$eq": "invalid-uuid-2"}},
              {"field2": {"$eq": true}},
              {"field5": {"$lte": 3}},
              {"field2": {"$in": [false, true]}},
              {"field5": {"$ne": 5}},
              {"field5": {"$gt": 9}},
              {"field3": {"$nin": ["value1", "value2"]}}
            ]
          }""",
        (cast(field("openUUIDField"), UUID.class).eq(cast(null, UUID.class)))
          .and(field("field2").eq(true))
          .and(field("field5").lessOrEqual(3))
          .and(
            or(
              field("field2").eq(false),
              field("field2").eq(true)
            )
          )
          .and(field("field5").notEqual(5).or(field("field5").isNull()))
          .and(field("field5").greaterThan(9))
          .and(
            or(
              and(
                field("field3").notEqualIgnoreCase("value1"),
                field("field3").notEqualIgnoreCase("value2")
              ),
              field("field3").isNull()
            )
          )
      ),
      Arguments.of(
        "not in list",
        """
          {"field1": {"$nin": ["value1", 2, true]}}""",
        or(
          and(
            field("field1").notEqualIgnoreCase("value1"),
            field("field1").notEqual(2),
            field("field1").notEqual(true)
          ),
          field("field1").isNull()
        )
      ),
      Arguments.of(
        "contains all for jsonb array (using $and with $eq)",
        """
          {"$and": [
            {"jsonbArrayField": {"$eq": "value1"}},
            {"jsonbArrayField": {"$eq": "value2"}}
          ]}""",
        DSL.and(
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")),
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value2"))
        )
      ),
      Arguments.of(
        "not contains all for jsonb array (using $and with $ne)",
        """
          {"$and": [
            {"jsonbArrayField": {"$ne": "value1"}},
            {"jsonbArrayField": {"$ne": "value2"}}
          ]}""",
        DSL.and(
          DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")).or(field("jsonbArrayField").isNull()),
          DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value2")).or(field("jsonbArrayField").isNull())
        )
      ),
      Arguments.of(
        "eq string for array field",
        """
          {"arrayField": {"$eq": "Some vALUE"}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array("Some vALUE"), String[].class))
      ),
      Arguments.of(
        "contains all numeric (using $and with $eq)",
        """
          {"$and": [
            {"arrayField": {"$eq": 10}}
          ]}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(10), String[].class))
      ),

      Arguments.of(
        "not contains all string (using $and with $ne)",
        """
          {"$and": [
            {"arrayField": {"$ne": "Some vALUE"}}
          ]}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array("Some vALUE"), String[].class))).or(field("arrayField").isNull())
      ),
      Arguments.of(
        "not contains all numeric (using $and with $ne)",
        """
          {"$and": [
            {"arrayField": {"$ne": 10}}
          ]}""",
        not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(10), String[].class))).or(field("arrayField").isNull())
      ),

      Arguments.of(
        "array field in string",
        """
          {"arrayField": {"$in": ["Some vALUE"]}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array("Some vALUE"), String[].class))
      ),
      Arguments.of(
        "array field in numeric",
        """
          {"arrayField": {"$in": [10]}}""",
        arrayOverlap(cast(field("arrayField"), String[].class), cast(array(10), String[].class))
      ),

      Arguments.of(
        "array field nin string",
        """
          {"arrayField": {"$nin": ["Some vALUE"]}}""",
        or(
          not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array("Some vALUE"), String[].class))),
          field("arrayField").isNull()
        )
      ),
      Arguments.of(
        "array field nin numeric",
        """
          {"arrayField": {"$nin": [10]}}""",
        or(
          not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(10), String[].class))),
          field("arrayField").isNull()
        )
      ),
      Arguments.of(
        "in for jsonb array",
        """
          {"jsonbArrayField": {"$in": ["value1", "value2"]}}""",
        DSL.or(
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")),
          DSL.condition("{0} @> jsonb_build_array({1}::text)", field("jsonbArrayField").cast(JSONB.class), DSL.val("value2"))
        )
      ),
      Arguments.of(
        "nin for jsonb array",
        """
          {"jsonbArrayField": {"$nin": ["value1", "value2"]}}""",
        or(
          and(
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")),
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value2"))
          ),
          field("jsonbArrayField").isNull()
        )
      ),

      Arguments.of(
        "complex condition 3",
        """
          {
            "$and": [
              {"field1": {"$eq": "some value"}},
              {"field2": {"$eq": true}},
              {"field5": {"$lte": 3}},
              {"field2": {"$in": [false, true]}},
              {"field5": {"$ne": 5}},
              {"field5": {"$gt": 9}},
              {"field3": {"$nin": ["value1", "value2"]}}
            ]
          }""",
        field("field1").equalIgnoreCase("some value")
          .and(field("field2").eq(true))
          .and(field("field5").lessOrEqual(3))
          .and(
            or(
              field("field2").eq(false),
              field("field2").eq(true)
            )
          )
          .and(field("field5").notEqual(5).or(field("field5").isNull()))
          .and(field("field5").greaterThan(9))
          .and(
            or(
              and(
                field("field3").notEqualIgnoreCase("value1"),
                field("field3").notEqualIgnoreCase("value2")
              ),
              field("field3").isNull()
            )
          )
      ),

      Arguments.of(
        "condition on a field with a filter value getter",
        """
          {"fieldWithFilterValueGetter": {"$eq": "Test value"}}""",
        field("thisIsAFilterValueGetter").eq("Test value".toLowerCase())
      ),

      Arguments.of(
        "condition on a field with a filter value getter and a value function",
        """
          {
             "$and": [
               {"fieldWithFilterValueGetterAndValueFunction": {"$eq": "Test value"}},
               {"fieldWithAValueFunction": {"$eq": "Test value2"}}
             ]
           }""",
        field("thisIsAFilterValueGetter").eq(field("lower(:value)", param("value", "Test value".toLowerCase())))
          .and(field("fieldWithAValueFunction").equalIgnoreCase(field("upper(:value)", String.class, param("value", "Test value2"))))
      ),

      Arguments.of(
        "in operator on a field with a valueFunction",
        """
          {"fieldWithAValueFunction": {"$in": ["value1", 2, true]}}""",
        or(
          field("fieldWithAValueFunction").equalIgnoreCase(field("upper(:value)", String.class, param("value", "value1"))),
          field("fieldWithAValueFunction").eq(field("upper(:value)", String.class, param("value", 2))),
          field("fieldWithAValueFunction").eq(field("upper(:value)", String.class, param("value", true))))
      ),

      Arguments.of(
        "not-in operator on a field with a valueFunction",
        """
          {"fieldWithAValueFunction": {"$nin": ["value1", 2, true]}}""",
        or(
          and(
            field("fieldWithAValueFunction").notEqualIgnoreCase(field("upper(:value)", String.class, param("value", "value1"))),
            field("fieldWithAValueFunction").notEqual(field("upper(:value)", String.class, param("value", 2))),
            field("fieldWithAValueFunction").notEqual(field("upper(:value)", String.class, param("value", true)))
          ),
          field("fieldWithAValueFunction").isNull()
        )
      ),

      Arguments.of(
        "eq conditions combined with booleanAnd on a field with a filter value getter and a value function",
        """
            {
              "$and": [
                { "arrayFieldWithValueFunction": { "$eq": "value1" } },
                { "arrayFieldWithValueFunction": { "$eq": "value2" } }
              ]
            }
          """,
        DSL.and(
          arrayOverlap(cast(field("foo(valueGetter)"), String[].class), cast(array(field("foo(:value)", String.class, param("value", "value1"))), String[].class)),
          arrayOverlap(cast(field("foo(valueGetter)"), String[].class), cast(array(field("foo(:value)", String.class, param("value", "value2"))), String[].class))
        )
      ),


      Arguments.of(
        "not contains all condition on a field with a filter value getter and a value function",
        """
          {
            "$and": [
              { "arrayFieldWithValueFunction": { "$ne": 10 } },
              { "arrayFieldWithValueFunction": { "$ne": 20 } }
            ]
          }
          """,
        DSL.and(
          not(arrayOverlap(cast(field("foo(valueGetter)"), String[].class), cast(array(field("foo(:value)", Integer.class, param("value", 10))), String[].class))).or(field("foo(valueGetter)").isNull()),
          not(arrayOverlap(cast(field("foo(valueGetter)"), String[].class), cast(array(field("foo(:value)", Integer.class, param("value", 20))), String[].class))).or(field("foo(valueGetter)").isNull())
        )
      ),

      Arguments.of(
        "empty",
        """
          {"field5": {"$empty": true}}""",
        field("field5").isNull()
      ),
      Arguments.of(
        "not empty",
        """
          {"field5": {"$empty": false}}""",
        field("field5").isNull().not()
      ),
      Arguments.of(
        "empty string",
        """
          {"field1": {"$empty": true}}""",
        field("field1").isNull().or(cast(field("field1"), String.class).eq(""))
      ),
      Arguments.of(
        "not empty string",
        """
          {"field1": {"$empty": false}}""",
        (field("field1").isNull().or(cast(field("field1"), String.class).eq(""))).not()
      ),
      Arguments.of(
        "empty array",
        """
          {"arrayField": {"$empty": true}}""",
        field("arrayField").isNull()
          .or(cardinality(cast(field("arrayField"), String[].class)).eq(0))
          .or(
            exists(
              selectOne()
                .from(unnest(cast(field("arrayField"), String[].class)).as("elem", "value"))
                .where(field(name("value")).isNull().or(falseCondition()))
            )
          )
      ),
      Arguments.of(
        "not empty array",
        """
          {"arrayField": {"$empty": false}}""",
        (field("arrayField").isNull()
          .or(cardinality(cast(field("arrayField"), String[].class)).eq(0))
          .or(
            exists(
              selectOne()
                .from(unnest(cast(field("arrayField"), String[].class)).as("elem", "value"))
                .where(field(name("value")).isNull().or(falseCondition()))
            )
          )).not()
      ),
      Arguments.of(
        "empty JSONB array",
        """
          {"jsonbArrayField": {"$empty": true}}""",
        field("jsonbArrayField").isNull()
          .or(field("jsonb_typeof({0})", String.class, field("jsonbArrayField")).eq("null"))
          .or(
            field("jsonb_typeof({0})", String.class, field("jsonbArrayField")).eq("array")
              .and(
                field("jsonb_array_length({0})", Integer.class, field("jsonbArrayField")).eq(0)
                  .or(
                    exists(
                      selectOne()
                        .from(
                          table("jsonb_array_elements({0})", field("jsonbArrayField"))
                            .as("elem", "value")
                        )
                        .where(field("({0})::text", String.class, field(name("value"))).eq("null").or(falseCondition()))
                    )
                  )
              )
          )
      ),
      Arguments.of(
        "not empty JSONB array",
        """
          {"jsonbArrayField": {"$empty": false}}""",
        not(
          field("jsonbArrayField").isNull()
            .or(field("jsonb_typeof({0})", String.class, field("jsonbArrayField")).eq("null"))
            .or(
              field("jsonb_typeof({0})", String.class, field("jsonbArrayField")).eq("array")
                .and(
                  field("jsonb_array_length({0})", Integer.class, field("jsonbArrayField")).eq(0)
                    .or(
                      exists(
                        selectOne()
                          .from(
                            table("jsonb_array_elements({0})", field("jsonbArrayField"))
                              .as("elem", "value")
                          )
                          .where(field("({0})::text", String.class, field(name("value"))).eq("null").or(falseCondition()))
                      )
                    )
                )
            )
        )
      ),
      Arguments.of(
        "empty JSONB string array",
        """
          {"jsonbStringArray": {"$empty": true}}""",
        field("jsonbStringArray").isNull()
          .or(field("jsonb_typeof({0})", String.class, field("jsonbStringArray")).eq("null"))
          .or(
            field("jsonb_typeof({0})", String.class, field("jsonbStringArray")).eq("array")
              .and(
                field("jsonb_array_length({0})", Integer.class, field("jsonbStringArray")).eq(0)
                  .or(
                    exists(
                      selectOne()
                        .from(
                          table("jsonb_array_elements({0})", field("jsonbStringArray"))
                            .as("elem", "value")
                        )
                        .where(
                          field("({0})::text", String.class, field(name("value"))).eq("null")
                            .or(field("({0})::text", String.class, field(name("value"))).eq("\"\""))
                        )
                    )
                  )
              )
          )
      ),
      Arguments.of(
        "empty nested string",
        """
          {"stringArrayField[*]->stringSubField": {"$empty": true}}""",
        field("stringSubField").isNull()
          .or(cardinality(cast(field("stringSubField"), String[].class)).eq(0))
          .or(
            exists(
              selectOne()
                .from(unnest(cast(field("stringSubField"), String[].class)).as("elem", "value"))
                .where(
                  field(name("value")).isNull()
                    .or(field(name("value"), String.class).eq(""))
                )
            )
          )
      ),
      Arguments.of(
        "not empty nested string",
        """
          {"stringArrayField[*]->stringSubField": {"$empty": false}}""",
        not(
          field("stringSubField").isNull()
            .or(cardinality(cast(field("stringSubField"), String[].class)).eq(0))
            .or(
              exists(
                selectOne()
                  .from(unnest(cast(field("stringSubField"), String[].class)).as("elem", "value"))
                  .where(
                    field(name("value")).isNull()
                      .or(field(name("value"), String.class).eq(""))
                  )
              )
            )
        )
      ),
      Arguments.of(
        "not in list array string",
        """
          {"arrayField": {"$nin": ["value1", "value2"]}}""",
        or(
          and(
            not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value1"), String[].class))),
            not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array("value2"), String[].class)))
          ),
          field("arrayField").isNull()
        )
      ),
      Arguments.of(
        "not in list array numeric",
        """
          {"arrayField": {"$nin": [123, 456]}}""",
        or(
          and(
            not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(123), String[].class))),
            not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(456), String[].class)))
          ),
          field("arrayField").isNull()
        )
      ),
      Arguments.of(
        "not in list array boolean",
        """
          {"arrayField": {"$nin": [true, false]}}""",
        or(
          and(
            not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(true), String[].class))),
            not(arrayOverlap(cast(field("arrayField"), String[].class), cast(array(false), String[].class)))
          ),
          field("arrayField").isNull()
        )
      ),
      Arguments.of(
        "not in list jsonb array string",
        """
          {"jsonbArrayField": {"$nin": ["value1", "value2"]}}""",
        or(
          and(
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value1")),
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val("value2"))
          ),
          field("jsonbArrayField").isNull()
        )
      ),
      Arguments.of(
        "not in list jsonb array numeric",
        """
          {"jsonbArrayField": {"$nin": [123, 456]}}""",
        or(
          and(
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val(123)),
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val(456))
          ),
          field("jsonbArrayField").isNull()
        )
      ),
      Arguments.of(
        "not in list jsonb array boolean",
        """
          {"jsonbArrayField": {"$nin": [true, false]}}""",
        or(
          and(
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val(true)),
            DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field("jsonbArrayField").cast(JSONB.class), DSL.val(false))
          ),
          field("jsonbArrayField").isNull()
        )
      ),
      Arguments.of(
        "starts_with array field",
        """
          {"arrayField": {"$starts_with": "prefix"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field("arrayField"), DSL.concat("prefix", "%"))
      ),
      Arguments.of(
        "starts_with array field with value function",
        """
          {"arrayFieldWithValueFunction": {"$starts_with": "prefix"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field("foo(valueGetter)"), DSL.concat(field("foo(:value)", String.class, param("value", "prefix")), "%"))
      ),
      Arguments.of(
        "starts_with jsonb array field",
        """
          {"jsonbArrayField": {"$starts_with": "prefix"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field("jsonbArrayField").cast(JSONB.class), DSL.concat("prefix", "%"))
      ),
      Arguments.of(
        "starts_with jsonb array field with value function",
        """
          {"jsonbArrayFieldWithValueFunction": {"$starts_with": "prefix"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field("foo(valueGetter)").cast(JSONB.class), DSL.concat(field("lower(:value)", String.class, param("value", "prefix")), "%"))
      ),
      Arguments.of(
        "starts_with array field with special characters",
        """
          {"arrayField": {"$starts_with": "test & special! chars"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field("arrayField"), DSL.concat(val("test & special! chars"), "%"))
      ),
      Arguments.of(
        "starts_with jsonb array field with special characters",
        """
          {"jsonbArrayField": {"$starts_with": "test & special! chars"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field("jsonbArrayField").cast(JSONB.class), DSL.concat(val("test & special! chars"), "%"))
      ),
      Arguments.of(
        "contains array field",
        """
          {"arrayField": {"$contains": "sub"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field("arrayField"), DSL.concat(inline("%"), inline("sub"), inline("%")))
      ),
      Arguments.of(
        "contains array field with value function",
        """
          {"arrayFieldWithValueFunction": {"$contains": "sub"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field("foo(valueGetter)"), DSL.concat(inline("%"), field("foo(:value)", String.class, param("value", "sub")), inline("%")))
      ),
      Arguments.of(
        "contains jsonb array field",
        """
          {"jsonbArrayField": {"$contains": "sub"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field("jsonbArrayField").cast(JSONB.class), DSL.concat(inline("%"), inline("sub"), inline("%")))
      ),
      Arguments.of(
        "contains jsonb array field with value function",
        """
          {"jsonbArrayFieldWithValueFunction": {"$contains": "sub"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field("foo(valueGetter)").cast(JSONB.class), DSL.concat(inline("%"), field("lower(:value)", String.class, param("value", "sub")), inline("%")))
      ),
      Arguments.of(
        "contains array field with special characters",
        """
          {"arrayField": {"$contains": "test & special! chars"}}""",
        condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field("arrayField"), DSL.concat(inline("%"), val("test & special! chars"), inline("%")))
      ),
      Arguments.of(
        "contains jsonb array field with special characters",
        """
          {"jsonbArrayField": {"$contains": "test & special! chars"}}""",
        condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field("jsonbArrayField").cast(JSONB.class), DSL.concat(inline("%"), val("test & special! chars"), inline("%")))
      ),
      Arguments.of(
        "eq nested array-object field string",
        """
          {"nested[*]->string": {"$eq": "foo bar"}}""",
        arrayOverlap(cast(field("nestStr"), String[].class), cast(array("foo bar"), String[].class))
      ),
      Arguments.of(
        "eq nested array-object field ruuid",
        """
          {"nested[*]->ruuid": {"$eq": "caf7d3db-bc1a-5551-b54d-360944585605"}}""",
        arrayOverlap(cast(field("nestRUuid"), String[].class), cast(array(cast(UUID.fromString("caf7d3db-bc1a-5551-b54d-360944585605"), UUID.class)), String[].class))
      ),
      Arguments.of(
        "eq nested array-object field invalid ranged uuid",
        """
          {"nested[*]->ruuid": {"$eq": "invalid"}}""",
        arrayOverlap(cast(field("nestRUuid"), String[].class), cast(array(cast(null, UUID.class)), String[].class))
      ),
      Arguments.of(
        "eq nested array-object field open uuid",
        """
          {"nested[*]->ouuid": {"$eq": "caf7d3db-bc1a-5551-b54d-360944585605"}}""",
        arrayOverlap(cast(field("nestOUuid"), String[].class), cast(array(cast(UUID.fromString("caf7d3db-bc1a-5551-b54d-360944585605"), UUID.class)), String[].class))
      ),
      Arguments.of(
        "eq nested array-object field invalid open uuid",
        """
          {"nested[*]->ouuid": {"$eq": "invalid"}}""",
        arrayOverlap(cast(field("nestOUuid"), String[].class), cast(array(cast(null, UUID.class)), String[].class))
      ),
      Arguments.of(
        "in nested array-object field string",
        """
          {"nested[*]->string": {"$in": ["foo", "bar"]}}""",
        arrayOverlap(cast(field("nestStr"), String[].class), cast(array("foo", "bar"), String[].class))
      ),
      Arguments.of(
        "in nested array-object field partially valid ranged uuid",
        """
          {"nested[*]->ruuid": {"$in": ["df3f3e8a-8694-59ad-ad52-3671613d02dc", "invalid"]}}""",
        arrayOverlap(cast(field("nestRUuid"), String[].class), cast(array(
          cast(UUID.fromString("df3f3e8a-8694-59ad-ad52-3671613d02dc"), UUID.class),
          cast(null, UUID.class)
        ), String[].class))
      ),
      Arguments.of(
        "in nested array-object field partially valid open uuid",
        """
          {"nested[*]->ouuid": {"$in": ["df3f3e8a-8694-59ad-ad52-3671613d02dc", "invalid"]}}""",
        arrayOverlap(cast(field("nestOUuid"), String[].class), cast(array(
          cast(UUID.fromString("df3f3e8a-8694-59ad-ad52-3671613d02dc"), UUID.class),
          cast(null, UUID.class)
        ), String[].class))
      ),
      Arguments.of(
        "equals boolean with matching default value",
        """
          {"booleanDefaultValue": {"$eq": false}}""",
        field("booleanDefaultValue").equal(false).or(field("booleanDefaultValue").isNull())
      ),
      Arguments.of(
        "equals boolean with non-matching default value",
        """
          {"booleanDefaultValue": {"$eq": true}}""",
        field("booleanDefaultValue").equal(true)
      ),
      Arguments.of(
        "not equals boolean with matching default value",
        """
          {"booleanDefaultValue": {"$ne": false}}""",
        field("booleanDefaultValue").notEqual(false)
      ),
      Arguments.of(
        "not equals boolean with non-matching default value",
        """
          {"booleanDefaultValue": {"$ne": true}}""",
        field("booleanDefaultValue").notEqual(true).or(field("booleanDefaultValue").isNull())
      ),
      Arguments.of(
        "equals string with matching default value",
        """
          {"stringDefaultValue": {"$eq": "default"}}""",
        field("stringDefaultValue").equalIgnoreCase("default").or(field("stringDefaultValue").isNull())
      ),
      Arguments.of(
        "equals string with non-matching default value",
        """
          {"stringDefaultValue": {"$eq": "something else"}}""",
        field("stringDefaultValue").equalIgnoreCase("something else")
      ),
      Arguments.of(
        "not equals string with matching default value",
        """
          {"stringDefaultValue": {"$ne": "default"}}""",
        field("stringDefaultValue").notEqualIgnoreCase("default")
      ),
      Arguments.of(
        "not equals string with non-matching default value",
        """
          {"stringDefaultValue": {"$ne": "something else"}}""",
        field("stringDefaultValue").notEqualIgnoreCase("something else").or(field("stringDefaultValue").isNull())
      ),
      Arguments.of(
        "in list with matching default value",
        """
          {"stringDefaultValue": {"$in": ["default", "another value"]}}""",
        or(
          field("stringDefaultValue").equalIgnoreCase("default"),
          field("stringDefaultValue").equalIgnoreCase("another value"),
          field("stringDefaultValue").isNull()
        )
      ),
      Arguments.of(
        "in list with non-matching default value",
        """
          {"stringDefaultValue": {"$in": ["a value", "another value"]}}""",
        or(
          field("stringDefaultValue").equalIgnoreCase("a value"),
          field("stringDefaultValue").equalIgnoreCase("another value")
        )
      ),
      Arguments.of(
        "not in list with matching default value",
        """
          {"stringDefaultValue": {"$nin": ["default", "another value"]}}""",
        and(
          field("stringDefaultValue").notEqualIgnoreCase("default"),
          field("stringDefaultValue").notEqualIgnoreCase("another value")
        )
      ),
      Arguments.of(
        "not in list with non-matching default value",
        """
          {"stringDefaultValue": {"$nin": ["a value", "another value"]}}""",
        or(
          and(
            field("stringDefaultValue").notEqualIgnoreCase("a value"),
            field("stringDefaultValue").notEqualIgnoreCase("another value")
          ),
          field("stringDefaultValue").isNull()
        )
      ),
      Arguments.of(
        "starts with string with matching default value",
        """
          {"stringDefaultValue": {"$starts_with": "default"}}""",
        field("stringDefaultValue").startsWithIgnoreCase("default").or(field("stringDefaultValue").isNull())
      ),
      Arguments.of(
        "starts with string with non-matching default value",
        """
          {"stringDefaultValue": {"$starts_with": "something else"}}""",
        field("stringDefaultValue").startsWithIgnoreCase("something else")
      ),
      Arguments.of(
        "contains string with matching default value",
        """
          {"stringDefaultValue": {"$contains": "default"}}""",
        field("stringDefaultValue").containsIgnoreCase("default").or(field("stringDefaultValue").isNull())
      ),
      Arguments.of(
        "contains string with non-matching default value",
        """
          {"stringDefaultValue": {"$contains": "something else"}}""",
        field("stringDefaultValue").containsIgnoreCase("something else")
      ),

      Arguments.of(
        "equals int with matching default value",
        """
          {"numberDefaultValue": {"$eq": 10}}""",
        field("numberDefaultValue").eq(10).or(field("numberDefaultValue").isNull())
      ),
      Arguments.of(
        "equals int with non-matching default value",
        """
          {"numberDefaultValue": {"$eq": 9}}""",
        field("numberDefaultValue").eq(9)
      ),
      Arguments.of(
        "not equals int with matching default value",
        """
          {"numberDefaultValue": {"$ne": 10}}""",
        field("numberDefaultValue").ne(10)
      ),
      Arguments.of(
        "not equals int with non-matching default value",
        """
          {"numberDefaultValue": {"$ne": 9}}""",
        field("numberDefaultValue").ne(9).or(field("numberDefaultValue").isNull())
      ),
      Arguments.of(
        "greater than int with matching default value",
        """
          {"numberDefaultValue": {"$gt": 9}}""",
        field("numberDefaultValue").greaterThan(9).or(field("numberDefaultValue").isNull())
      ),
      Arguments.of(
        "greater than int with non-matching default value",
        """
          {"numberDefaultValue": {"$gt": 11}}""",
        field("numberDefaultValue").greaterThan(11)
      ),
      Arguments.of(
        "greater than or equal int with matching default value",
        """
          {"numberDefaultValue": {"$gte": 9}}""",
        field("numberDefaultValue").greaterOrEqual(9).or(field("numberDefaultValue").isNull())
      ),
      Arguments.of(
        "greater than or equal int with non-matching default value",
        """
          {"numberDefaultValue": {"$gte": 11}}""",
        field("numberDefaultValue").greaterOrEqual(11)
      ),
      Arguments.of(
        "less than int with matching default value",
        """
          {"numberDefaultValue": {"$lt": 11}}""",
        field("numberDefaultValue").lessThan(11).or(field("numberDefaultValue").isNull())
      ),
      Arguments.of(
        "less than int with non-matching default value",
        """
          {"numberDefaultValue": {"$lt": 9}}""",
        field("numberDefaultValue").lessThan(9)
      ),
      Arguments.of(
        "less than or equal int with matching default value",
        """
          {"numberDefaultValue": {"$lte": 11}}""",
        field("numberDefaultValue").lessOrEqual(11).or(field("numberDefaultValue").isNull())
      ),
      Arguments.of(
        "less than or equal int with non-matching default value",
        """
          {"numberDefaultValue": {"$lte": 9}}""",
        field("numberDefaultValue").lessOrEqual(9)
      ),

      // The next 2 scenarios shouldn't occur in practice, but we should still ensure the default-values code handles them gracefully
      Arguments.of(
        "greater than int with invalid value",
        """
          {"numberDefaultValue": {"$gt": "invalid"}}""",
        field("numberDefaultValue").greaterThan("invalid")
      ),
      Arguments.of(
        "less than int with invalid value",
        """
          {"numberDefaultValue": {"$lt": "invalid"}}""",
        field("numberDefaultValue").lessThan("invalid")
      ),
      Arguments.of(
        "empty for int with default value",
        """
          {"numberDefaultValue": {"$empty": true}}""",
        falseCondition()
      )
    );
  }

  @ParameterizedTest
  @MethodSource("jooqConditionsSource")
  void shouldGetJooqConditionForFqlCondition(String label, String fqlCondition, Condition expectedCondition) {
    Condition actualCondition = fqlToSqlConverter.getSqlCondition(fqlCondition, entityType);
    assertEquals(expectedCondition, actualCondition, "Jooq Condition equals FQL Condition for " + label);
  }

  @Test
  void shouldThrowExceptionForInvalidColumn() {
    String fqlWithNonExistingColumn = """
      {"non_existing_column": {"$nin": ["value1", 2, true]}}
      """;
    assertThrows(
      FieldNotFoundException.class,
      () -> fqlToSqlConverter.getSqlCondition(fqlWithNonExistingColumn, entityType)
    );
  }

  @Test
  void shouldThrowExceptionForInvalidDateTimeValue() {
    String invalidDateFql = """
      {"field4": {"$eq": "03-09-2024"}}""";
    assertThrows(
      InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition(invalidDateFql, entityType)
    );
  }

  @Test
  void shouldGenerateMarcSubfieldContainsCondition() {
    // Representative end-to-end check that a MARC subfield reference routes into the MARC exists-subquery
    // against the correct table/field_no/subfield_no. The other operator tests assume routing works and
    // assert only the operator-specific shape; the exact clause SQL is verified in MarcSqlFactoryTest.
    String rendered = renderMarcCondition("""
      {"marc_245_a": {"$contains": "Shakespeare"}}""");

    assertTrue(rendered.contains("diku_mod_fqm_manager.src_srs_marc_indexers"));
    assertTrue(rendered.contains("marc.field_no = '245'"));
    assertTrue(rendered.contains("marc.subfield_no = 'a'"));
    assertTrue(rendered.contains("strpos(lower(marc.value), "));
    assertTrue(rendered.toLowerCase().contains("shakespeare"));
    assertFalse(rendered.contains(" like "));
  }

  // Equality-style operator routing across the two MARC value-handling paths: subfield/tag values
  // (lower(marc.value)) and indicators (lower(marc.ind1)). The exact clause SQL is verified in
  // MarcSqlFactoryTest; here we only assert that each operator routes to the right clause shape.
  @ParameterizedTest(name = "{0}")
  @MethodSource("marcEqualityOperatorCases")
  void shouldRouteMarcEqualityOperator(String label, String fql,
                                       List<String> mustContain, List<String> mustNotContain) {
    String rendered = renderMarcCondition(fql).toLowerCase();
    mustContain.forEach(fragment ->
      assertTrue(rendered.contains(fragment), () -> label + " should contain: " + fragment));
    mustNotContain.forEach(fragment ->
      assertFalse(rendered.contains(fragment), () -> label + " should not contain: " + fragment));
  }

  static List<Arguments> marcEqualityOperatorCases() {
    // Fragments are lower-cased to match the lower-cased rendered SQL. eq/in are positive EXISTS; ne/nin
    // are NOT EXISTS. Indicators use lower(marc.ind1) with no subfield_no constraint.
    return List.of(
      Arguments.of("subfield eq", fql("marc_245_a", "$eq", "Shakespeare"),
        mustContain("exists (select", "lower(marc.value) =", "'shakespeare'"),
        mustNotContain("not exists")),
      Arguments.of("subfield ne", fql("marc_245_a", "$ne", "Shakespeare"),
        mustContain("not exists (select", "lower(marc.value) ="),
        mustNotContain()),
      Arguments.of("subfield in", fqlIn("marc_245_a", "$in", "alpha", "beta"),
        mustContain(" or ", "exists (select", "lower(marc.value) =", "'alpha'", "'beta'"),
        mustNotContain("not exists")),
      Arguments.of("subfield nin", fqlIn("marc_245_a", "$nin", "alpha", "beta"),
        mustContain(" and ", "not exists (select", "lower(marc.value) =", "'alpha'", "'beta'"),
        mustNotContain()),
      Arguments.of("indicator eq", fql("marc_245_ind1", "$eq", "1"),
        mustContain("exists (select", "lower(marc.ind1) =", "'1'"),
        mustNotContain("not exists", "subfield_no")),
      Arguments.of("indicator ne", fql("marc_245_ind1", "$ne", "1"),
        mustContain("not exists (select", "lower(marc.ind1) ="),
        mustNotContain("subfield_no")),
      Arguments.of("indicator in", fqlIn("marc_245_ind1", "$in", "0", "1"),
        mustContain(" or ", "exists (select", "lower(marc.ind1) =", "'0'", "'1'"),
        mustNotContain("not exists", "subfield_no")),
      Arguments.of("indicator nin", fqlIn("marc_245_ind1", "$nin", "0", "1"),
        mustContain(" and ", "not exists (select", "lower(marc.ind1) =", "'0'", "'1'"),
        mustNotContain("subfield_no")),
      // multi-indicator: ind1 and ind2 both pinned + subfield target -> value comparison pinned by ind1, ind2, subfield
      Arguments.of("dual-indicator subfield eq", fql("marc_245_ind1_1_ind2_2_a", "$eq", "History"),
        mustContain("exists (select", "lower(marc.value) =", "'history'", "lower(marc.ind1) = '1'",
          "lower(marc.ind2) = '2'", "marc.subfield_no = 'a'"),
        mustNotContain("not exists")),
      // multi-indicator: ind1 constrained, ind2 is the target -> compares ind2, pinned by ind1, no subfield
      Arguments.of("constrained indicator target in", fqlIn("marc_245_ind1_1_ind2", "$in", "0", "4"),
        mustContain(" or ", "exists (select", "lower(marc.ind2) =", "'0'", "'4'", "lower(marc.ind1) = '1'"),
        mustNotContain("not exists", "subfield_no")),
      // mirror: ind2 constrained, ind1 is the target
      Arguments.of("constrained indicator target eq (mirror)", fql("marc_245_ind2_1_ind1", "$eq", "3"),
        mustContain("exists (select", "lower(marc.ind1) =", "'3'", "lower(marc.ind2) = '1'"),
        mustNotContain("not exists", "subfield_no"))
    );
  }

  // Single-value FQL condition, e.g. fql("marc_245_a", "$eq", "Shakespeare") -> {"marc_245_a": {"$eq": "Shakespeare"}}.
  private static String fql(String field, String op, String value) {
    return "{\"%s\": {\"%s\": \"%s\"}}".formatted(field, op, value);
  }

  // Array-value FQL condition for $in/$nin, e.g. fqlIn("marc_245_a", "$in", "a", "b") -> {"marc_245_a": {"$in": ["a", "b"]}}.
  private static String fqlIn(String field, String op, String... values) {
    String array = String.join(", ", Arrays.stream(values).map(value -> "\"" + value + "\"").toList());
    return "{\"%s\": {\"%s\": [%s]}}".formatted(field, op, array);
  }

  // SQL fragments the rendered condition must include / must not include (see shouldRouteMarcEqualityOperator).
  private static List<String> mustContain(String... fragments) {
    return List.of(fragments);
  }

  private static List<String> mustNotContain(String... fragments) {
    return List.of(fragments);
  }

  @Test
  void shouldMapBlankTokenForMarcIndicator() {
    String rendered = renderMarcCondition("""
      {"marc_245_ind1": {"$eq": "blank"}}""");

    // The public "blank" token maps to the stored '#'.
    assertTrue(rendered.contains("lower(marc.ind1) ="));
    assertTrue(rendered.contains("'#'"));
    assertFalse(rendered.toLowerCase().contains("blank"));
  }

  @Test
  void shouldGenerateMarcLeaderPositionCondition() {
    String rendered = renderMarcCondition("""
      {"marc_ldr_p06": {"$eq": "A"}}""");

    // Leader positions correlate against the leader view on marc_id alone, comparing the stored column as-is.
    assertTrue(rendered.contains("diku_mod_fqm_manager.src_srs_marc_indexers_leader"));
    assertTrue(rendered.contains("exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers_leader marc where marc.marc_id = "));
    assertTrue(rendered.contains("marc.p_06 = lower('A')"));
    assertFalse(rendered.contains("field_no"));
  }

  @Test
  void shouldMatchNothingOnLeaderPositionsEndingPast22() {
    entityType = MarcSqlFactory.addSyntheticColumns(entityType, List.of("marc_ldr_p23", "marc_ldr_p20_25"), "diku");

    for (String query : List.of(
      fql("marc_ldr_p23", "$eq", "a"),
      fql("marc_ldr_p23", "$ne", "a"),
      fql("marc_ldr_p20_25", "$starts_with", "4")
    )) {
      assertTrue(renderMarcCondition(query).contains("'' <> ''"), query);
    }
  }

  @Test
  void shouldGenerateMarcLeaderCrossColumnRangeCondition() {
    String rendered = renderMarcCondition("""
      {"marc_ldr_p05_07": {"$in": ["nam", "cam"]}}""");

    assertTrue(rendered.contains("substring(marc.p_00_04 || marc.p_05 ||"));
    assertTrue(rendered.contains("from 6 for 3) = lower('nam')"));
    assertTrue(rendered.contains("from 6 for 3) = lower('cam')"));
  }

  @Test
  void shouldMapBlankTokenForMarcLeaderPosition() {
    assertTrue(renderMarcCondition("""
      {"marc_ldr_p06": {"$eq": "blank"}}""").contains("marc.p_06 = lower('#')"));
    assertTrue(renderMarcCondition("""
      {"marc_ldr_p06": {"$ne": "BLANK"}}""").contains("marc.p_06 = lower('#')"));
  }

  @Test
  void shouldRejectPatternOperatorsOnSingleMarcLeaderPosition() {
    for (String fql : List.of(
      "{\"marc_ldr_p06\": {\"$starts_with\": \"a\"}}",
      "{\"marc_ldr_p06\": {\"$contains\": \"a\"}}"
    )) {
      assertThrows(InvalidFqlException.class, () -> fqlToSqlConverter.getSqlCondition(fql, entityType));
    }
  }

  @Test
  void shouldAllowPatternOperatorsOnMarcLeaderRange() {
    assertTrue(renderMarcCondition("""
      {"marc_ldr_p05_07": {"$starts_with": "n"}}""").contains("starts_with(substring("));
    assertTrue(renderMarcCondition("""
      {"marc_ldr_p05_07": {"$contains": "am"}}""").contains("strpos(substring("));
  }

  @Test
  void shouldRejectBlankTokenForMarcLeaderRange() {
    for (String fql : List.of(
      "{\"marc_ldr_p05_07\": {\"$eq\": \"blank\"}}",
      "{\"marc_ldr_p05_07\": {\"$in\": [\"nam\", \"BLANK\"]}}",
      "{\"marc_ldr_p05_07\": {\"$contains\": \"blank\"}}"
    )) {
      assertThrows(InvalidFqlException.class, () -> fqlToSqlConverter.getSqlCondition(fql, entityType));
    }
  }

  @Test
  void shouldMapBackslashBlanksToStoredHashForMarcLeaderPositions() {
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_ldr_p17", "$eq", "\\"))
      .contains("marc.p_17 = lower('#')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_ldr_p05_07", "$eq", "\\\\\\"))
      .contains("from 6 for 3) = lower('###')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_ldr_p05_07", "$eq", "n\\m"))
      .contains("from 6 for 3) = lower('n#m')"));
  }

  @Test
  void shouldGenerateMarcLeaderEmptyCondition() {
    String rendered = renderMarcCondition("""
      {"marc_ldr_p06": {"$empty": true}}""");

    assertTrue(rendered.contains("not (exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers_leader marc"));
    assertTrue(rendered.contains("marc.p_06 <> ''"));
  }

  @Test
  void shouldGenerateMarcControlFieldPositionCondition() {
    String rendered = renderMarcCondition("""
      {"marc_008_p06": {"$eq": "a"}}""");

    assertTrue(rendered.contains("diku_mod_fqm_manager.src_srs_marc_indexers"));
    assertTrue(rendered.contains("marc.field_no = '008'"));
    assertTrue(rendered.contains("lower(substring(marc.value from 7 for 1)) = lower('a')"));
    assertTrue(rendered.contains("length(marc.value) >= 7"));
    assertFalse(rendered.contains("replace("));
    assertFalse(rendered.contains("marc_ldr"));
    assertFalse(rendered.contains("ind1"));
  }

  @Test
  void shouldGenerateMarcControlFieldRangeCondition() {
    String rendered = renderMarcCondition("""
      {"marc_008_p35_37": {"$in": ["eng", "fre"]}}""");

    assertTrue(rendered.contains("lower(substring(marc.value from 36 for 3)) = lower('eng')"));
    assertTrue(rendered.contains("lower(substring(marc.value from 36 for 3)) = lower('fre')"));
    // The whole range has to exist, so a 36-character 008 never matches.
    assertTrue(rendered.contains("length(marc.value) >= 38"));
  }

  @Test
  void shouldMapBlankTokenToStoredSpaceForMarcControlFieldPosition() {
    assertTrue(renderMarcConditionVerbatim("""
      {"marc_008_p06": {"$eq": "blank"}}""")
      .contains("lower(substring(marc.value from 7 for 1)) = lower(' ')"));
    assertTrue(renderMarcConditionVerbatim("""
      {"marc_008_p06": {"$ne": "BLANK"}}""")
      .contains("lower(substring(marc.value from 7 for 1)) = lower(' ')"));
  }

  @Test
  void shouldMapBackslashBlanksToStoredSpacesForMarcControlFieldPositions() {
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_008_p06", "$eq", "\\"))
      .contains("lower(substring(marc.value from 7 for 1)) = lower(' ')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_008_p11_14", "$eq", "\\\\\\\\"))
      .contains("lower(substring(marc.value from 12 for 4)) = lower('    ')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_008_p35_37", "$eq", "e\\g"))
      .contains("lower(substring(marc.value from 36 for 3)) = lower('e g')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_006_p00", "$ne", "\\"))
      .contains("lower(substring(marc.value from 1 for 1)) = lower(' ')"));
  }

  @Test
  void shouldMapBackslashBlanksInEveryValueOfAnInList() {
    String rendered = renderMarcConditionVerbatim("""
      {"marc_008_p35_37": {"$in": ["\\\\x", "e\\\\"]}}""");

    assertTrue(rendered.contains("lower(substring(marc.value from 36 for 3)) = lower(' x')"));
    assertTrue(rendered.contains("lower(substring(marc.value from 36 for 3)) = lower('e ')"));
  }

  @Test
  void shouldRejectPatternOperatorsOnSingleMarcControlFieldPosition() {
    for (String fql : List.of(
      "{\"marc_008_p06\": {\"$starts_with\": \"a\"}}",
      "{\"marc_008_p06\": {\"$contains\": \"a\"}}"
    )) {
      assertThrows(InvalidFqlException.class, () -> fqlToSqlConverter.getSqlCondition(fql, entityType));
    }
  }

  @Test
  void shouldAllowPatternOperatorsOnMarcControlFieldRange() {
    assertTrue(renderMarcCondition("""
      {"marc_008_p35_37": {"$starts_with": "en"}}""").contains("starts_with(lower(substring("));
    assertTrue(renderMarcCondition("""
      {"marc_008_p35_37": {"$contains": "ng"}}""").contains("strpos(lower(substring("));
  }

  @Test
  void shouldRejectBlankTokenForMarcControlFieldRange() {
    for (String fql : List.of(
      "{\"marc_008_p35_37\": {\"$eq\": \"blank\"}}",
      "{\"marc_008_p35_37\": {\"$in\": [\"eng\", \"BLANK\"]}}"
    )) {
      assertThrows(InvalidFqlException.class, () -> fqlToSqlConverter.getSqlCondition(fql, entityType));
    }
  }

  @Test
  void shouldGenerateMarcControlFieldEmptyCondition() {
    String rendered = renderMarcCondition("""
      {"marc_008_p06": {"$empty": true}}""");

    assertTrue(rendered.contains("not (exists (select 1 from diku_mod_fqm_manager.src_srs_marc_indexers marc"));
    assertTrue(rendered.contains("marc.field_no = '008'"));
    assertTrue(rendered.contains("lower(substring(marc.value from 7 for 1)) <> ''"));
    // An 008 too short to reach the position is empty there.
    assertTrue(rendered.contains("length(marc.value) >= 7"));
  }

  @Test
  void shouldRejectUnsupportedOperatorsOnMarcIndicator() {
    assertThrows(
      InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition("{\"marc_245_ind1\": {\"$contains\": \"1\"}}", entityType)
    );
    assertThrows(
      InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition("{\"marc_245_ind1\": {\"$empty\": true}}", entityType)
    );
  }

  static List<String> unsupportedMarcConditions() {
    List<String> conditions = new ArrayList<>();
    for (String field : List.of("marc_245_a", "marc_245", "marc_ldr_p06", "marc_ldr_p05_07", "marc_008_p06", "marc_008_p35_37")) {
      for (String operator : List.of("$gt", "$gte", "$lt", "$lte", "$regex")) {
        conditions.add("{\"%s\": {\"%s\": \"a\"}}".formatted(field, operator));
      }
    }
    return conditions;
  }

  @ParameterizedTest
  @MethodSource("unsupportedMarcConditions")
  void shouldRejectUnsupportedOperatorsOnMarcFields(String fql) {
    InvalidFqlException exception = assertThrows(InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition(fql, entityType));
    assertTrue(exception.getError().getParameters().get(0).getValue().contains("support only"));
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "{\"marc_ldr_p06\": {\"$eq\": null}}",
    "{\"marc_245_a\": {\"$ne\": null}}",
    "{\"marc_245_ind1\": {\"$in\": [null]}}",
    "{\"marc_ldr_p05_07\": {\"$nin\": [\"nam\", null]}}",
    "{\"marc_008_p06\": {\"$eq\": null}}",
    "{\"marc_008_p35_37\": {\"$nin\": [\"eng\", null]}}"
  })
  void shouldRejectNullValuesOnMarcFields(String fql) {
    InvalidFqlException exception = assertThrows(InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition(fql, entityType));
    assertEquals("MARC field values must not be null", exception.getError().getParameters().get(0).getValue());
  }

  @Test
  void shouldGenerateConstrainedSubfieldMarcCondition() {
    String rendered = renderMarcCondition("""
      {"marc_245_ind1_7_a": {"$contains": "Shakespeare"}}""");

    // Single EXISTS constraining field_no + fixed indicator + subfield_no on the same row, targeting value.
    assertTrue(rendered.contains("exists (select"));
    assertTrue(rendered.contains("marc.field_no = '245'"));
    assertTrue(rendered.contains("lower(marc.ind1) = '7'"));
    assertTrue(rendered.contains("marc.subfield_no = 'a'"));
    assertTrue(rendered.contains("strpos(lower(marc.value), "));
    assertTrue(rendered.toLowerCase().contains("shakespeare"));
  }

  @Test
  void shouldGenerateDualIndicatorSubfieldMarcCondition() {
    String rendered = renderMarcCondition("""
      {"marc_245_ind1_1_ind2_2_a": {"$contains": "Shakespeare"}}""");

    // Single EXISTS pinning field_no + ind1 + ind2 + subfield_no on the same row, targeting value.
    assertTrue(rendered.contains("exists (select"));
    assertTrue(rendered.contains("marc.field_no = '245'"));
    assertTrue(rendered.contains("lower(marc.ind1) = '1'"));
    assertTrue(rendered.contains("lower(marc.ind2) = '2'"));
    assertTrue(rendered.contains("marc.subfield_no = 'a'"));
    assertTrue(rendered.contains("strpos(lower(marc.value), "));
    assertTrue(rendered.toLowerCase().contains("shakespeare"));
  }

  @Test
  void shouldRejectUnsupportedOperatorsOnConstrainedIndicatorTarget() {
    // The target is an indicator, so text/presence operators are rejected just like a bare indicator field.
    assertThrows(
      InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition("{\"marc_245_ind1_1_ind2\": {\"$contains\": \"1\"}}", entityType)
    );
  }

  @Test
  void shouldMapBlankForConstrainedSubfieldMarcCondition() {
    String rendered = renderMarcCondition("""
      {"marc_245_ind1_blank_a": {"$eq": "History"}}""");

    // The blank indicator token in the field name is fixed to the stored '#'.
    assertTrue(rendered.contains("lower(marc.ind1) = '#'"));
    assertTrue(rendered.contains("marc.subfield_no = 'a'"));
    assertTrue(rendered.contains("lower(marc.value) ="));
  }

  @Test
  void shouldMatchMarcPatternValuesLiterally() {
    String contains = renderMarcCondition("""
      {"marc_245_a": {"$contains": "50%_off"}}""");
    assertTrue(contains.contains("strpos(lower(marc.value), "));
    assertTrue(contains.contains("lower('50%_off')"));
    assertFalse(contains.contains(" like "));

    String startsWith = renderMarcCondition("""
      {"marc_245_a": {"$starts_with": "50%"}}""");
    assertTrue(startsWith.contains("starts_with(lower(marc.value), "));
    assertTrue(startsWith.contains("lower('50%')"));
    assertFalse(startsWith.contains(" like "));
  }

  @Test
  void shouldGenerateTagOnlyMarcCondition() {
    String rendered = renderMarcCondition("""
      {"marc_245": {"$contains": "Shakespeare"}}""");

    assertTrue(rendered.contains("marc.field_no = '245'"));
    assertTrue(rendered.contains("strpos(lower(marc.value), "));
    assertTrue(rendered.toLowerCase().contains("shakespeare"));
    // tag-only matches any subfield, so there is no subfield_no constraint.
    assertFalse(rendered.contains("subfield_no"));
  }

  @Test
  void shouldGenerateMarcSubfieldStartsWithCondition() {
    String rendered = renderMarcCondition("""
      {"marc_245_a": {"$starts_with": "Sha"}}""");

    assertTrue(rendered.contains("starts_with(lower(marc.value), "));
    assertTrue(rendered.toLowerCase().contains("sha"));
  }

  @Test
  void shouldGenerateMarcSubfieldEmptyConditions() {
    // $empty: true -> NOT (a present, non-empty value exists)
    String empty = renderMarcCondition("""
      {"marc_245_a": {"$empty": true}}""");
    assertTrue(empty.contains("not (exists"));
    assertTrue(empty.contains("is not null"));
    assertTrue(empty.contains("<> ''"));

    // $empty: false -> a present, non-empty value exists
    String notEmpty = renderMarcCondition("""
      {"marc_245_a": {"$empty": false}}""");
    assertTrue(notEmpty.contains("exists (select"));
    assertFalse(notEmpty.contains("not (exists"));
    assertTrue(notEmpty.contains("is not null"));
    assertTrue(notEmpty.contains("<> ''"));
  }

  @Test
  void shouldThrowWhenMarcFieldCannotResolveQueryContext() {
    // A MARC-typed column with no generic "marc" placeholder cannot resolve a query context. This must fail
    // fast rather than fall through to generic field handling, which would emit SQL referencing the `marc`
    // subquery alias outside its subquery.
    EntityType entityTypeWithoutPlaceholder = new EntityType()
      .name("no-marc-placeholder")
      .columns(List.of(
        new EntityTypeColumn().name("marc_245_a").queryable(true).dataType(new MarcType().dataType("marcType"))
      ));

    assertThrows(
      FieldNotFoundException.class,
      () -> fqlToSqlConverter.getSqlCondition("{\"marc_245_a\": {\"$eq\": \"x\"}}", entityTypeWithoutPlaceholder)
    );
  }

  // ---- \ for blanks (MODFQMMGR-1234) ----------------------------------------------------------------------------

  private static final String USE_BACKSLASH_MESSAGE = "Use \\ for a blank";

  // JSON-escapes the raw value, so a single backslash is passed as "\\" in the query.
  private static String fqlJson(String field, String op, String rawValue) {
    return fql(field, op, rawValue.replace("\\", "\\\\"));
  }

  private static String fqlJsonIn(String field, String op, String... rawValues) {
    return fqlIn(field, op, Arrays.stream(rawValues).map(value -> value.replace("\\", "\\\\")).toArray(String[]::new));
  }

  private void assertRejectedWithBackslashHint(String fql) {
    InvalidFqlException exception =
      assertThrows(InvalidFqlException.class, () -> fqlToSqlConverter.getSqlCondition(fql, entityType), fql);

    assertTrue(
      exception.getError().getParameters().stream().anyMatch(parameter -> USE_BACKSLASH_MESSAGE.equals(parameter.getValue())),
      () -> fql + " should explain to use \\ for a blank, but got " + exception.getError().getParameters()
    );
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {
    "{\"marc_ldr_p06\": {\"$eq\": \"#\"}}",
    "{\"marc_ldr_p06\": {\"$ne\": \" \"}}",
    "{\"marc_ldr_p05_07\": {\"$eq\": \"n#m\"}}",
    "{\"marc_ldr_p05_07\": {\"$contains\": \"n m\"}}",
    "{\"marc_008_p06\": {\"$eq\": \"#\"}}",
    "{\"marc_008_p06\": {\"$in\": [\"a\", \" \"]}}",
    "{\"marc_008_p11_14\": {\"$nin\": [\"####\"]}}",
    "{\"marc_008_p35_37\": {\"$starts_with\": \"e g\"}}",
    "{\"marc_006_p00\": {\"$eq\": \"#\"}}",
    "{\"marc_008\": {\"$contains\": \"1985 nyu\"}}",
    "{\"marc_008\": {\"$eq\": \"1985####nyu\"}}",
    "{\"marc_006\": {\"$starts_with\": \"a#\"}}",
    "{\"marc_007\": {\"$ne\": \" \"}}",
    "{\"marc_245_ind1\": {\"$eq\": \"#\"}}",
    "{\"marc_245_ind1\": {\"$eq\": \" \"}}",
    "{\"marc_245_ind2\": {\"$in\": [\"1\", \"#\"]}}",
    "{\"marc_245_ind1\": {\"$nin\": [\" \"]}}",
  })
  void shouldRejectHashAndSpacesAsBlanks(String fql) {
    assertRejectedWithBackslashHint(fql);
  }

  @Test
  void shouldRejectBlanksWithoutBackslashBeforeAnythingElse() {
    // Rejected even though "blank" on its own would have been fine, and regardless of case or position in the value.
    assertRejectedWithBackslashHint(fqlJson("marc_008_p06", "$eq", " blank"));
    assertRejectedWithBackslashHint(fqlJson("marc_008", "$contains", "a#b\\c"));
  }

  @Test
  void shouldMapBackslashToStoredSpaceForWholeControlFieldValues() {
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_008", "$contains", "1985\\\\\\\\nyu"))
      .contains("strpos(lower(marc.value), lower('1985    nyu')) > 0"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_006", "$eq", "a\\"))
      .contains("lower(marc.value) = lower('a ')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_007", "$starts_with", "\\a"))
      .contains("starts_with(lower(marc.value), lower(' a'))"));
    assertTrue(renderMarcConditionVerbatim(fqlJsonIn("marc_008", "$in", "\\", "a"))
      .contains("lower(marc.value) = lower(' ')"));
  }

  @Test
  void shouldMapBackslashAndBlankTokenToStoredHashForIndicators() {
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_245_ind1", "$eq", "\\")).contains("lower(marc.ind1) = lower('#')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_245_ind2", "$ne", "\\")).contains("lower(marc.ind2) = lower('#')"));
    assertTrue(renderMarcConditionVerbatim(fqlJsonIn("marc_245_ind1", "$in", "\\", "1"))
      .contains("lower(marc.ind1) = lower('#')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_245_ind1", "$eq", "blank")).contains("lower(marc.ind1) = lower('#')"));
  }

  @Test
  void shouldLeaveBlanksAloneOutsideLeaderControlFieldsAndIndicators() {
    // Whole 001-005, data fields and subfields: a space is a space and a backslash and # are literal characters.
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_001", "$contains", "a b#\\c"))
      .contains("strpos(lower(marc.value), lower('a b#\\c')) > 0"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_245_a", "$eq", "the art # of\\war"))
      .contains("lower(marc.value) = lower('the art # of\\war')"));
    assertTrue(renderMarcConditionVerbatim(fqlJson("marc_245", "$starts_with", "a b"))
      .contains("starts_with(lower(marc.value), lower('a b'))"));
  }

  @Test
  void shouldKeepRejectingTheBlankTokenOnRangesAndPointToBackslash() {
    String query = fql("marc_008_p35_37", "$eq", "blank");

    InvalidFqlException exception = assertThrows(
      InvalidFqlException.class,
      () -> fqlToSqlConverter.getSqlCondition(query, entityType)
    );

    assertTrue(
      exception.getError().getParameters().stream()
        .anyMatch(parameter -> parameter.getValue().contains("\\") && !parameter.getValue().contains("'#'")),
      () -> "The range error should point to \\ rather than #: " + exception.getError().getParameters()
    );
  }

  @Test
  void shouldMapBackslashThroughTheBoundParameterPathToo() {
    // Values over the inline limit are bound rather than inlined; the mapped value must be what gets bound.
    String longValue = "1985\\\\\\\\nyu" + "x".repeat(40);
    Condition condition = fqlToSqlConverter.getSqlCondition(fqlJson("marc_008", "$contains", longValue), entityType);

    List<Object> bound = DSL.using(org.jooq.SQLDialect.POSTGRES).extractBindValues(condition);

    assertEquals(List.of("1985    nyu" + "x".repeat(40)), bound.stream().map(Object::toString).toList());
    assertFalse(DSL.using(org.jooq.SQLDialect.POSTGRES).render(condition).contains("1985"));
  }

  @Test
  void shouldMapBackslashThroughTheBoundParameterPathForPositionsToo() {
    // A contains search over a wide range can exceed the inline limit, so its value is bound rather than inlined.
    String longValue = "\\".repeat(2) + "a".repeat(35);
    Condition condition = fqlToSqlConverter.getSqlCondition(fqlJson("marc_008_p00_39", "$contains", longValue), entityType);

    List<Object> bound = DSL.using(org.jooq.SQLDialect.POSTGRES).extractBindValues(condition);

    assertEquals(List.of("  " + "a".repeat(35)), bound.stream().map(Object::toString).toList());
  }

  // The rendering above, but without collapsing whitespace, so inline literals made of blanks stay exact.
  private String renderMarcConditionVerbatim(String fqlQuery) {
    return fqlToSqlConverter.getSqlCondition(fqlQuery, entityType).toString();
  }

  private String renderMarcCondition(String fqlQuery) {
    return fqlToSqlConverter.getSqlCondition(fqlQuery, entityType).toString().replaceAll("\\s+", " ");
  }
}
