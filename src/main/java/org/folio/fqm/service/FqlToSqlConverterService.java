package org.folio.fqm.service;

import org.folio.fql.model.AndCondition;
import org.folio.fql.model.EmptyCondition;
import org.folio.fql.model.EqualsCondition;
import org.folio.fql.model.FieldCondition;
import org.folio.fql.model.FqlCondition;
import org.folio.fql.model.GreaterThanCondition;
import org.folio.fql.model.InCondition;
import org.folio.fql.model.LessThanCondition;
import org.folio.fql.model.NotEqualsCondition;
import org.folio.fql.model.NotInCondition;
import org.folio.fql.model.RegexCondition;
import org.folio.fql.model.StartsWithCondition;
import org.folio.fql.model.ContainsCondition;
import org.folio.fql.model.field.MarcFieldName;
import org.folio.fql.service.FqlService;
import org.folio.fql.service.FqlValidationService;
import org.folio.fqm.exception.FieldNotFoundException;
import org.folio.fqm.exception.InvalidFqlException;
import org.folio.fqm.utils.MarcSqlFactory;
import org.folio.fqm.utils.MarcSqlFactory.MarcQueryContext;
import org.folio.fqm.utils.SqlFieldIdentificationUtils;
import org.folio.querytool.domain.dto.ArrayType;
import org.folio.querytool.domain.dto.DateTimeType;
import org.folio.querytool.domain.dto.EntityDataType;
import org.folio.querytool.domain.dto.EntityType;
import org.folio.querytool.domain.dto.Field;
import org.folio.querytool.domain.dto.JsonbArrayType;
import org.folio.querytool.domain.dto.MarcType;
import org.jooq.Condition;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.array;
import static org.jooq.impl.DSL.arrayOverlap;
import static org.jooq.impl.DSL.cast;
import static org.jooq.impl.DSL.cardinality;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.falseCondition;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.not;
import static org.jooq.impl.DSL.or;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.jooq.impl.DSL.unnest;

/**
 * Class responsible for converting an FQL query to SQL query
 */
@Service
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
public class FqlToSqlConverterService {

  /**
   * This regex matches the ISO_LOCAL_DATE format. Required: yyyy-MM-dd.
   * If datetime is provided in this form, a date-wise comparison will be performed. In other words,
   * any record matching the provided date will be retrieved. If datetime is provided in any other form,
   * an exact comparison will be performed.
   */
  public static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
  public static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS").withZone(ZoneId.of("UTC"));
  protected static final String UUID_REGEX = "[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}";
  private static final String DATE_REGEX = "^\\d{4}-\\d{2}-\\d{2}$";
  private static final String DATE_TIME_REGEX = "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}$";
  private static final String STRING_TYPE = "stringType";
  private static final String RANGED_UUID_TYPE = "rangedUUIDType";
  private static final String STRING_UUID_TYPE = "stringUUIDType";
  private static final String OPEN_UUID_TYPE = "openUUIDType";
  private static final String ARRAY_TYPE = "arrayType";
  private static final String JSONB_ARRAY_TYPE = "jsonbArrayType";
  private static final String DATE_TYPE = "dateType";
  private static final String OBJECT_TYPE = "objectType";
  private static final int INLINE_STRING_CHARACTER_LIMIT = 32;
  // Users write a blank as a backslash in the Leader, 006/007/008 and indicators, matching quickMARC. SRS stores it as
  // '#' in the leader view and the indicator columns, and as a space in 006/007/008 values.
  private static final String STORED_BLANK_HASH = "#";
  private static final String STORED_BLANK_SPACE = " ";

  private final FqlService fqlService;

  /**
   * Converts the given FQL query string to the corresponding SQL query
   */
  public Condition getSqlCondition(String fqlCriteria, EntityType entityType) {
    FqlCondition<?> fqlCondition = fqlService.getFql(fqlCriteria).fqlCondition();
    return getSqlCondition(fqlCondition, entityType);
  }

  /**
   * Converts the given FQL condition to the corresponding SQL query
   */
  public static Condition getSqlCondition(FqlCondition<?> fqlCondition, EntityType entityType) {
    if (fqlCondition instanceof FieldCondition<?> fieldCondition) {
      Field fqmField = getField(fieldCondition, entityType);
      if (fqmField.getDataType() instanceof MarcType) {
        MarcQueryContext marcQueryContext =
          MarcSqlFactory.createQueryContext(entityType, fieldCondition.field().getColumnName())
            .orElseThrow(() -> new FieldNotFoundException(entityType.getName(), fieldCondition.field()));
        return handleMarcCondition(fieldCondition, entityType, marcQueryContext);
      }

      final org.jooq.Field<Object> field = field(fieldCondition, entityType);

      Condition validation = null;
      if (Boolean.TRUE.equals(fqmField.getValidated())) {
        String dataType = getFieldDataTypeName(entityType, fieldCondition);
        validation = validateCondition(field, dataType);
      }

      Condition baseCondition = switch (fqlCondition.getClass().getSimpleName()) {
        case "EqualsCondition" -> handleEquals((EqualsCondition) fqlCondition, entityType, field);
        case "NotEqualsCondition" -> handleNotEquals((NotEqualsCondition) fqlCondition, entityType, field);
        case "InCondition" -> handleIn((InCondition) fqlCondition, entityType, field);
        case "NotInCondition" -> handleNotIn((NotInCondition) fqlCondition, entityType, field);
        case "GreaterThanCondition" -> handleGreaterThan((GreaterThanCondition) fqlCondition, entityType, field);
        case "LessThanCondition" -> handleLessThan((LessThanCondition) fqlCondition, entityType, field);
        case "RegexCondition" -> handleRegEx((RegexCondition) fqlCondition, entityType, field);
        case "StartsWithCondition" -> handleStartsWith((StartsWithCondition) fqlCondition, entityType, field);
        case "ContainsCondition" -> handleContains((ContainsCondition) fqlCondition, entityType, field);
        case "EmptyCondition" -> handleEmpty((EmptyCondition) fqlCondition, entityType, field);
        default -> falseCondition();
      };

      Condition validationCondition = (validation != null) ? validation.and(baseCondition) : baseCondition;
      return applyDefaultValueLogic(validationCondition, fieldCondition, fqmField.getDefaultValue(), field, entityType);

    } else {
      return switch (fqlCondition.getClass().getSimpleName()) {
        case "AndCondition" -> handleAnd((AndCondition) fqlCondition, entityType);
        default -> falseCondition();
      };
    }
  }

  private static Condition handleEquals(EqualsCondition equalsCondition, EntityType entityType, org.jooq.Field<Object> field) {
    if (isDateTimeCondition(equalsCondition, entityType)) {
      return handleDateTime(equalsCondition, field, entityType);
    }
    String dataType = getFieldDataTypeName(entityType, equalsCondition);
    if (ARRAY_TYPE.equals(dataType)) {
      var valueArray = cast(array(valueField(equalsCondition.value(), equalsCondition, entityType)), String[].class);
      return arrayOverlap(cast(field, String[].class), valueArray);
    }
    if (JSONB_ARRAY_TYPE.equals(dataType)) {
      var transformedValue = valueField(equalsCondition.value(), equalsCondition, entityType);
      return DSL.condition("{0} @> jsonb_build_array({1}::text)", field.cast(JSONB.class), transformedValue);
    }
    String filterFieldDataType = getFieldForFiltering(equalsCondition, entityType).getDataType().getDataType();
    if (RANGED_UUID_TYPE.equals(filterFieldDataType) || OPEN_UUID_TYPE.equals(filterFieldDataType)) {
      String value = (String) equalsCondition.value();
      return cast(field, UUID.class).eq(cast(value, UUID.class));
    }
    if (STRING_TYPE.equals(dataType) || STRING_UUID_TYPE.equals(dataType)) {
      return caseInsensitiveComparison(equalsCondition, entityType, field, (String) equalsCondition.value(), org.jooq.Field::equalIgnoreCase, org.jooq.Field::eq);
    }
    return field.eq(valueField(equalsCondition.value(), equalsCondition, entityType));
  }

  private static Condition handleNotEquals(NotEqualsCondition notEqualsCondition, EntityType entityType, org.jooq.Field<Object> field) {
    String dataType = getFieldDataTypeName(entityType, notEqualsCondition);
    String filterFieldDataType = getFieldForFiltering(notEqualsCondition, entityType).getDataType().getDataType();
    Condition baseCondition;
    if (isDateTimeCondition(notEqualsCondition, entityType)) {
      baseCondition = handleDateTime(notEqualsCondition, field, entityType);
    } else if (ARRAY_TYPE.equals(dataType)) {
      var valueArray = cast(array(valueField(notEqualsCondition.value(), notEqualsCondition, entityType)), String[].class);
      baseCondition = not(arrayOverlap(cast(field, String[].class), valueArray));
    } else if (JSONB_ARRAY_TYPE.equals(dataType)) {
      var transformedValue = valueField(notEqualsCondition.value(), notEqualsCondition, entityType);
      baseCondition = DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field.cast(JSONB.class), transformedValue);
    } else if (RANGED_UUID_TYPE.equals(filterFieldDataType) || OPEN_UUID_TYPE.equals(filterFieldDataType)) {
      try {
        UUID uuidValue = UUID.fromString((String) notEqualsCondition.value());
        baseCondition = cast(field, UUID.class).ne(cast(uuidValue, UUID.class));
      } catch (IllegalArgumentException e) {
        baseCondition = trueCondition();
      }
    } else if (STRING_TYPE.equals(dataType) || STRING_UUID_TYPE.equals(dataType)) {
      baseCondition = caseInsensitiveComparison(
        notEqualsCondition,
        entityType,
        field,
        (String) notEqualsCondition.value(),
        org.jooq.Field::notEqualIgnoreCase,
        org.jooq.Field::ne
      );
    } else {
      baseCondition = field.ne(valueField(notEqualsCondition.value(), notEqualsCondition, entityType));
    }
    return baseCondition;
  }

  private static Condition handleDateTime(FieldCondition<?> fieldCondition, org.jooq.Field<Object> field, EntityType entityType) {
    String dateString = (String) fieldCondition.value();
    Condition condition = falseCondition();
    LocalDateTime dateTime;

    if (dateString.matches(DATE_REGEX)) {
      dateTime = LocalDate.parse(dateString, DATE_FORMATTER).atStartOfDay();
    } else if (dateString.matches(DATE_TIME_REGEX)) {
      dateTime = LocalDateTime.parse(dateString, DATE_TIME_FORMATTER);
    } else {
      throw new InvalidFqlException(fieldCondition.toString(), Map.of(fieldCondition.field().toString(), dateString));
    }

    LocalDateTime nextDayDateTime = dateTime.plusDays(1);
    if (fieldCondition instanceof EqualsCondition) {
      condition = field.greaterOrEqual(valueField(dateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType))
        .and(field.lessThan(valueField(nextDayDateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType)));
    } else if (fieldCondition instanceof NotEqualsCondition) {
      condition = field.greaterOrEqual(valueField(nextDayDateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType))
        .or(field.lessThan(valueField(dateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType)));
    } else if (fieldCondition instanceof GreaterThanCondition greaterThanCondition) {
      if (greaterThanCondition.orEqualTo()) {
        condition = field.greaterOrEqual(valueField(dateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType));
      } else {
        condition = field.greaterOrEqual(valueField(nextDayDateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType));
      }
    } else if (fieldCondition instanceof LessThanCondition lessThanCondition) {
      if (lessThanCondition.orEqualTo()) {
        condition = field.lessThan(valueField(nextDayDateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType));
      } else {
        condition = field.lessThan(valueField(dateTime.format(DATE_TIME_FORMATTER), fieldCondition, entityType));
      }
    }
    return condition;
  }

  private static Field getField(FieldCondition<?> fieldCondition, EntityType entityType) {
    return FqlValidationService
      .findFieldDefinition(fieldCondition.field(), entityType)
      .orElseThrow(() -> new FieldNotFoundException(entityType.getName(), fieldCondition.field()));
  }

  private static Field getFieldForFiltering(FieldCondition<?> fieldCondition, EntityType entityType) {
    return FqlValidationService
      .findFieldDefinitionForQuerying(fieldCondition.field(), entityType)
      .orElseThrow(() -> new FieldNotFoundException(entityType.getName(), fieldCondition.field()));
  }

  private static boolean isDateTimeCondition(FieldCondition<?> fieldCondition, EntityType entityType) {
    EntityDataType dataType = getFieldForFiltering(fieldCondition, entityType).getDataType();
    return dataType instanceof DateTimeType;
  }

  private static Condition handleIn(InCondition inCondition, EntityType entityType, org.jooq.Field<Object> field) {
    String dataType = getFieldDataTypeName(entityType, inCondition);

    if (ARRAY_TYPE.equals(dataType)) {
      var valueList = inCondition
        .value().stream()
        .map(val -> valueField(val, inCondition, entityType))
        .toArray(org.jooq.Field[]::new);
      var valueArray = cast(array(valueList), String[].class);
      return arrayOverlap(cast(field, String[].class), valueArray);
    }

    if (JSONB_ARRAY_TYPE.equals(dataType)) {
      List<Condition> conditionList = inCondition
        .value().stream()
        .map(val -> {
          var transformedValue = valueField(val, inCondition, entityType);
          return DSL.condition("{0} @> jsonb_build_array({1}::text)", field.cast(JSONB.class), transformedValue);
        })
        .toList();
      return or(conditionList);
    }

    List<Condition> conditionList = inCondition.value().stream()
      .map(val -> {
        String filterFieldDataType = getFieldForFiltering(inCondition, entityType).getDataType().getDataType();
        if (RANGED_UUID_TYPE.equals(filterFieldDataType) || OPEN_UUID_TYPE.equals(filterFieldDataType)) {
          if (val instanceof String value) {
            return cast(field, UUID.class).eq(cast(value, UUID.class));
          }
          return field.eq(val);
        }
        if (val instanceof String value) {
          return caseInsensitiveComparison(inCondition, entityType, field, value, org.jooq.Field::equalIgnoreCase, org.jooq.Field::eq);
        }
        return field.eq(valueField(val, inCondition, entityType));
      })
      .toList();
    return or(conditionList);
  }

  private static Condition handleNotIn(NotInCondition notInCondition, EntityType entityType, org.jooq.Field<Object> field) {
    String dataType = getFieldDataTypeName(entityType, notInCondition);

    if (ARRAY_TYPE.equals(dataType)) {
      List<Condition> conditionList = notInCondition
        .value().stream()
        .map(val -> {
          var valueArray = cast(array(valueField(val, notInCondition, entityType)), String[].class);
          return not(arrayOverlap(cast(field, String[].class), valueArray));
        })
        .toList();
      return and(conditionList);
    }

    if (JSONB_ARRAY_TYPE.equals(dataType)) {
      List<Condition> conditionList = notInCondition
        .value().stream()
        .map(val -> {
          var transformedValue = valueField(val, notInCondition, entityType);
          return DSL.condition("NOT({0} @> jsonb_build_array({1}::text))", field.cast(JSONB.class), transformedValue);
        })
        .toList();
      return and(conditionList);
    }

    List<Condition> conditionList = notInCondition
      .value().stream()
      .map(val -> {
        String filterFieldDataType = getFieldForFiltering(notInCondition, entityType).getDataType().getDataType();
        if (RANGED_UUID_TYPE.equals(filterFieldDataType) || OPEN_UUID_TYPE.equals(filterFieldDataType)) {
          if (val instanceof String value) {
            try {
              UUID uuidValue = UUID.fromString(value);
              return cast(field, UUID.class).ne(cast(uuidValue, UUID.class));
            } catch (IllegalArgumentException e) {
              return trueCondition();
            }
          }
          return field.notEqual(val);
        }
        if (val instanceof String value) {
          return caseInsensitiveComparison(notInCondition, entityType, field, value, org.jooq.Field::notEqualIgnoreCase, org.jooq.Field::notEqual);
        }
        return field.notEqual(valueField(val, notInCondition, entityType));
      })
      .toList();
    return and(conditionList);
  }

  private static Condition handleGreaterThan(GreaterThanCondition greaterThanCondition, EntityType entityType, org.jooq.Field<Object> field) {
    if (isDateTimeCondition(greaterThanCondition, entityType)) {
      return handleDateTime(greaterThanCondition, field, entityType);
    }
    if (greaterThanCondition.orEqualTo()) {
      return field.greaterOrEqual(valueField(greaterThanCondition.value(), greaterThanCondition, entityType));
    }
    return field.greaterThan(valueField(greaterThanCondition.value(), greaterThanCondition, entityType));
  }

  private static Condition handleLessThan(LessThanCondition lessThanCondition, EntityType entityType, org.jooq.Field<Object> field) {
    if (isDateTimeCondition(lessThanCondition, entityType)) {
      return handleDateTime(lessThanCondition, field, entityType);
    }
    if (lessThanCondition.orEqualTo()) {
      return field.lessOrEqual(valueField(lessThanCondition.value(), lessThanCondition, entityType));
    }
    return field.lessThan(valueField(lessThanCondition.value(), lessThanCondition, entityType));
  }

  private static Condition handleAnd(AndCondition andCondition, EntityType entityType) {
    return and(andCondition.value().stream().map(c -> getSqlCondition(c, entityType)).toList());
  }

  private static Condition handleRegEx(RegexCondition regexCondition, EntityType entityType, org.jooq.Field<Object> field) {
    // perform case-insensitive regex search
    String dataType = getFieldDataTypeName(entityType, regexCondition);
    if (ARRAY_TYPE.equals(dataType)) {
      return condition("exists (select 1 from unnest({0}) where unnest ~* {1})", field, valueField(regexCondition.value(), regexCondition, entityType));
    }
    if (JSONB_ARRAY_TYPE.equals(dataType)) {
      return condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ~* {1})", field.cast(JSONB.class), valueField(regexCondition.value(), regexCondition, entityType));
    }
    return condition("{0} ~* {1}", field, valueField(regexCondition.value(), regexCondition, entityType));
  }

  private static Condition handleContains(ContainsCondition containsCondition, EntityType entityType, org.jooq.Field<Object> field) {
    String dataType = getFieldDataTypeName(entityType, containsCondition);
    if (ARRAY_TYPE.equals(dataType)) {
      return condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field, DSL.concat(inline("%"), valueField(containsCondition.value(), containsCondition, entityType), inline("%")));
    }
    if (JSONB_ARRAY_TYPE.equals(dataType)) {
      return condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field.cast(JSONB.class), DSL.concat(inline("%"), valueField(containsCondition.value(), containsCondition, entityType), inline("%")));
    }
    return caseInsensitiveComparison(containsCondition, entityType, field, containsCondition.value(),
      org.jooq.Field::containsIgnoreCase, org.jooq.Field::contains);
  }

  private static Condition handleMarcCondition(FieldCondition<?> fieldCondition, EntityType entityType,
                                               MarcQueryContext marcQueryContext) {
    MarcFieldName marcField = marcQueryContext.marcField();
    Object conditionValue = fieldCondition.value();
    if (conditionValue == null || conditionValue instanceof List<?> values && values.stream().anyMatch(Objects::isNull)) {
      throw new InvalidFqlException(
        fieldCondition.toString(),
        Map.of(fieldCondition.field().toString(), "MARC field values must not be null")
      );
    }
    if (marcField.isIndicatorTarget()) {
      return handleMarcIndicatorCondition(fieldCondition, entityType, marcQueryContext);
    }
    BiFunction<Object, FieldCondition<?>, org.jooq.Field<String>> marcValueField = marcValueFieldFor(marcField, entityType);
    return switch (fieldCondition) {
      case EqualsCondition equalsCondition -> marcRowComparison(marcQueryContext, "=",
        marcValueField.apply(equalsCondition.value(), equalsCondition), true);
      case NotEqualsCondition notEqualsCondition -> marcRowComparison(marcQueryContext, "=",
        marcValueField.apply(notEqualsCondition.value(), notEqualsCondition), false);
      case InCondition inCondition -> or(inCondition.value().stream()
        .map(value -> marcRowComparison(marcQueryContext, "=", marcValueField.apply(value, inCondition), true))
        .toList());
      case NotInCondition notInCondition -> and(notInCondition.value().stream()
        .map(value -> marcRowComparison(marcQueryContext, "=", marcValueField.apply(value, notInCondition), false))
        .toList());
      // Plain text comparisons rather than LIKE, so characters like % and _ in the value are matched literally.
      case StartsWithCondition startsWithCondition -> condition(marcQueryContext.existsClause("starts_with(%s, {0})"),
        marcValueField.apply(startsWithCondition.value(), startsWithCondition));
      case ContainsCondition containsCondition -> condition(marcQueryContext.existsClause("strpos(%s, {0}) > 0"),
        marcValueField.apply(containsCondition.value(), containsCondition));
      case EmptyCondition emptyCondition -> handleMarcEmpty(emptyCondition, marcQueryContext);
      default -> throw new InvalidFqlException(
        fieldCondition.toString(),
        Map.of(fieldCondition.field().toString(),
          "MARC fields support only the eq, ne, in, nin, starts_with, contains, and empty operators")
      );
    };
  }

  private static BiFunction<Object, FieldCondition<?>, org.jooq.Field<String>> marcValueFieldFor(MarcFieldName marcField,
                                                                                               EntityType entityType) {
    if (marcField.isPositionTarget()) {
      return (value, condition) -> positionValueField(value, condition, entityType, marcField);
    }
    if (MarcSqlFactory.isWholeControlFieldWithBlanks(marcField)) {
      return (value, condition) -> blankAwareValueField(Objects.toString(value, null), STORED_BLANK_SPACE, condition, entityType);
    }
    return (value, condition) -> marcQueryValueField(value, condition, entityType);
  }

  /**
   * Indicators are coded single characters, so only equality-style operators (eq/ne/in/nin) are meaningful;
   * text and presence operators are rejected. A blank is written as a backslash (or the {@code blank} token) and
   * maps to the stored {@code '#'}; a raw {@code '#'} or a space is rejected.
   */
  private static Condition handleMarcIndicatorCondition(FieldCondition<?> fieldCondition, EntityType entityType,
                                                        MarcQueryContext marcQueryContext) {
    return switch (fieldCondition) {
      case EqualsCondition equalsCondition -> marcRowComparison(marcQueryContext, "=",
        indicatorValueField(equalsCondition.value(), equalsCondition, entityType), true);
      case NotEqualsCondition notEqualsCondition -> marcRowComparison(marcQueryContext, "=",
        indicatorValueField(notEqualsCondition.value(), notEqualsCondition, entityType), false);
      case InCondition inCondition -> or(inCondition.value().stream()
        .map(value -> marcRowComparison(marcQueryContext, "=", indicatorValueField(value, inCondition, entityType), true))
        .toList());
      case NotInCondition notInCondition -> and(notInCondition.value().stream()
        .map(value -> marcRowComparison(marcQueryContext, "=", indicatorValueField(value, notInCondition, entityType), false))
        .toList());
      default -> throw new InvalidFqlException(
        fieldCondition.toString(),
        Map.of(fieldCondition.field().toString(),
          "MARC indicator fields support only the eq, ne, in, and nin operators")
      );
    };
  }

  private static Condition handleStartsWith(StartsWithCondition startsWithCondition, EntityType entityType, org.jooq.Field<Object> field) {
    String dataType = getFieldDataTypeName(entityType, startsWithCondition);
    if (ARRAY_TYPE.equals(dataType)) {
      return condition("exists (select 1 from unnest({0}) where unnest ilike {1})", field, DSL.concat(valueField(startsWithCondition.value(), startsWithCondition, entityType), inline("%")));
    }
    if (JSONB_ARRAY_TYPE.equals(dataType)) {
      return condition("exists (select 1 from jsonb_array_elements_text({0}) as elem where elem ilike {1})", field.cast(JSONB.class), DSL.concat(valueField(startsWithCondition.value(), startsWithCondition, entityType), inline("%")));
    }
    return caseInsensitiveComparison(startsWithCondition, entityType, field, startsWithCondition.value(),
      org.jooq.Field::startsWithIgnoreCase, org.jooq.Field::startsWith);
  }


  /**
   * Handle $empty operator.
   * <p>
   * "empty" means:
   * - field is not present
   * - field is NULL
   * - empty array
   * - OR any element of array is NULL (and "" for string elements)
   *
   * Note: For fields with a default value, NULL is treated as that default value. Therefore, a field with a
   * default value is never considered empty.
   */
  private static Condition handleEmpty(EmptyCondition emptyCondition, EntityType entityType, org.jooq.Field<Object> field) {
    boolean isEmpty = Boolean.TRUE.equals(emptyCondition.value());
    Field fqmField = getField(emptyCondition, entityType);
    if (fqmField.getDefaultValue() != null) {
      // A field with a default value is never empty.
      // Thus, return falseCondition if $empty is true and trueCondition if $empty is false
      return isEmpty ? falseCondition() : trueCondition();
    }


    String fieldType = getFieldDataTypeName(entityType, emptyCondition);
    String elementType = resolveArrayElementType(entityType, emptyCondition);

    Condition empty = switch (fieldType) {
      case STRING_TYPE -> field.isNull().or(cast(field, String.class).eq(""));

      case ARRAY_TYPE -> {
        org.jooq.Field<String[]> array = cast(field, String[].class);
        org.jooq.Field<String> value = DSL.field(name("value"), String.class);
        Condition containsNullValue = value.isNull();
        Condition containsEmptyString = STRING_TYPE.equals(elementType)
          ? value.eq("")
          : DSL.falseCondition();

        Condition containsEmptyElement = exists(
          selectOne()
            .from(unnest(array).as("elem", "value"))
            .where(containsNullValue.or(containsEmptyString))
        );

        yield field.isNull()
          .or(cardinality(array).eq(0))
          .or(containsEmptyElement);
      }

      case JSONB_ARRAY_TYPE -> {
        org.jooq.Field<String> jsonbType = DSL.field("jsonb_typeof({0})", String.class, field);
        Condition jsonbIsNull = jsonbType.eq("null");
        Condition jsonbIsArray = jsonbType.eq("array");

        org.jooq.Field<Integer> jsonbCardinality = DSL.field("jsonb_array_length({0})", Integer.class, field);
        Condition isEmptyArray = jsonbCardinality.eq(0);

        org.jooq.Field<String> valueText = DSL.field("({0})::text", String.class, DSL.field(name("value")));
        Condition containsNullValue = valueText.eq("null");

        Condition containsEmptyString = STRING_TYPE.equals(elementType) ? valueText.eq("\"\"") : DSL.falseCondition();

        Condition containsEmptyElement = exists(
          selectOne()
            .from(
              table("jsonb_array_elements({0})", field)
                .as("elem", "value")
            )
            .where(containsNullValue.or(containsEmptyString))
        );

        yield field.isNull()
          .or(jsonbIsNull)
          .or(
            jsonbIsArray.and(
              isEmptyArray.or(containsEmptyElement)
            )
          );
      }
      default -> field.isNull();
    };
    return isEmpty ? empty : empty.not();
  }

  private static Condition handleMarcEmpty(EmptyCondition emptyCondition, MarcQueryContext marcQueryContext) {
    boolean isEmpty = Boolean.TRUE.equals(emptyCondition.value());
    Condition present = condition(marcQueryContext.presenceClause());
    return isEmpty ? present.not() : present;
  }

  private static Condition validateCondition(org.jooq.Field<?> field, String dataType) {
    Condition validationCheck = switch (dataType) {
      case RANGED_UUID_TYPE, OPEN_UUID_TYPE, STRING_UUID_TYPE -> field.likeRegex(UUID_REGEX);
      default -> trueCondition();
    };
    return field.isNull().or(validationCheck);
  }

  /**
   * Apply default value logic to a condition. When a field has a default value, NULL is treated as that default value.
   * This method determines whether to include NULL values in query results by checking if the default value
   * would satisfy the condition.
   *
   * @param baseCondition  The base SQL condition before applying default value logic
   * @param fieldCondition The FQL condition being evaluated
   * @param defaultValue   The default value for the field (null if no default value)
   * @param field          The JOOQ field reference
   * @param entityType     The entity type
   * @return The condition with default value logic applied
   */
  private static Condition applyDefaultValueLogic(
    Condition baseCondition,
    FieldCondition<?> fieldCondition,
    Object defaultValue,
    org.jooq.Field<Object> field,
    EntityType entityType
  ) {

    boolean includeNull;

    if (defaultValue == null) {
      // No default value: use original FQL semantics
      // NOT operators should include NULLs, positive operators should not
      includeNull = isNegativeOperator(fieldCondition);
    } else {
      includeNull = shouldIncludeNull(fieldCondition, defaultValue, entityType);
    }

    return includeNull ? baseCondition.or(field.isNull()) : baseCondition;
  }

  private static boolean isNegativeOperator(FqlCondition<?> fqlCondition) {
    return fqlCondition instanceof NotEqualsCondition || fqlCondition instanceof NotInCondition;
  }

  /**
   * Determine whether NULL values should be included in the query results based on the default value.
   *
   * @param fieldCondition The FQL condition being evaluated
   * @param defaultValue   The default value for the field
   * @param entityType     The entity type
   * @return true if null values should be included in the results
   */
  private static boolean shouldIncludeNull(FieldCondition<?> fieldCondition, Object defaultValue, EntityType entityType) {
    return switch (fieldCondition.getClass().getSimpleName()) {
      case "EqualsCondition" -> {
        EqualsCondition eq = (EqualsCondition) fieldCondition;
        yield valuesMatch(eq.value(), defaultValue, fieldCondition, entityType);
      }
      case "NotEqualsCondition" -> {
        NotEqualsCondition neq = (NotEqualsCondition) fieldCondition;
        yield !valuesMatch(neq.value(), defaultValue, fieldCondition, entityType);
      }
      case "InCondition" -> {
        InCondition in = (InCondition) fieldCondition;
        // If default value is in the list, include NULLs
        yield in.value().stream().anyMatch(val -> valuesMatch(val, defaultValue, fieldCondition, entityType));
      }
      case "NotInCondition" -> {
        NotInCondition notIn = (NotInCondition) fieldCondition;
        // If default value is NOT in the list, include NULLs
        yield notIn.value().stream().noneMatch(val -> valuesMatch(val, defaultValue, fieldCondition, entityType));
      }
      case "GreaterThanCondition" -> {
        GreaterThanCondition gt = (GreaterThanCondition) fieldCondition;
        yield defaultValueSatisfiesGreaterThan(defaultValue, gt.value(), gt.orEqualTo());
      }
      case "LessThanCondition" -> {
        LessThanCondition lt = (LessThanCondition) fieldCondition;
        yield defaultValueSatisfiesLessThan(defaultValue, lt.value(), lt.orEqualTo());
      }
      case "StartsWithCondition" -> {
        StartsWithCondition sw = (StartsWithCondition) fieldCondition;
        yield defaultValueSatisfiesStartsWith(defaultValue, sw.value());
      }
      case "ContainsCondition" -> {
        ContainsCondition contains = (ContainsCondition) fieldCondition;
        yield defaultValueSatisfiesContains(defaultValue, contains.value());
      }
      case "EmptyCondition" -> false;
      default -> false;
    };
  }

  /**
   * Check if two values match, considering case-insensitivity for strings.
   * Assumes default values are properly typed for their fields (validated at entity type creation).
   */
  private static boolean valuesMatch(Object queryValue, Object defaultValue, FieldCondition<?> fieldCondition, EntityType entityType) {
    // For string fields, use case-insensitive comparison
    String dataType = getFieldDataTypeName(entityType, fieldCondition);
    if (STRING_TYPE.equals(dataType) || STRING_UUID_TYPE.equals(dataType)) {
      String defaultStr = (String) defaultValue;
      return defaultStr.equalsIgnoreCase(queryValue.toString());
    }

    // For other types, use standard equality
    return queryValue.equals(defaultValue);
  }

  /**
   * Check if the default value satisfies a greater-than condition
   */
  private static boolean defaultValueSatisfiesGreaterThan(Object defaultValue, Object queryValue, boolean orEqualTo) {
    if (!defaultValue.getClass().equals(queryValue.getClass())) {
      return false;
    }

    Comparable<Object> defaultComparable = (Comparable<Object>) defaultValue;
    int comparison = defaultComparable.compareTo(queryValue);
    return orEqualTo ? comparison >= 0 : comparison > 0;
  }

  /**
   * Check if the default value satisfies a less-than condition
   */
  private static boolean defaultValueSatisfiesLessThan(Object defaultValue, Object queryValue, boolean orEqualTo) {
    if (!defaultValue.getClass().equals(queryValue.getClass())) {
      return false;
    }

    Comparable<Object> defaultComparable = (Comparable<Object>) defaultValue;
    int comparison = defaultComparable.compareTo(queryValue);
    return orEqualTo ? comparison <= 0 : comparison < 0;
  }

  /**
   * Check if the default value satisfies a startsWith condition
   */
  private static boolean defaultValueSatisfiesStartsWith(Object defaultValue, String prefix) {
    return defaultValue.toString().toLowerCase().startsWith(prefix.toLowerCase());
  }

  /**
   * Check if the default value satisfies a contains condition
   */
  private static boolean defaultValueSatisfiesContains(Object defaultValue, String substring) {
    return defaultValue.toString().toLowerCase().contains(substring.toLowerCase());
  }

  /**
   * Create a case-insensitive comparison of the given fieldCondition with the given entityType.
   * <p /><b>Note: This method always converts the comparison value to lower-case, while the field will be converted
   * to lower-case only if it does not have a filterValueGetter (currently, we assume the filterValueGetter
   * will convert the field to lower-case. If that assumption changes, this method will need to be updated)</b>
   *
   * @param value                      The value side of the string comparison (i.e., the value being compared to the field)
   * @param toCaseInsensitiveCondition The function to build a Condition where the field is converted to lower-case
   * @param toCaseSensitiveCondition   The function to build a Condition where the field is *not* converted to lower-case
   */
  private static Condition caseInsensitiveComparison(FieldCondition<?> fieldCondition, EntityType entityType, org.jooq.Field<Object> field, String value,
                                                     BiFunction<org.jooq.Field<Object>, org.jooq.Field<String>, Condition> toCaseInsensitiveCondition,
                                                     BiFunction<org.jooq.Field<Object>, org.jooq.Field<Object>, Condition> toCaseSensitiveCondition) {
    Field entityField = getFieldForFiltering(fieldCondition, entityType);
    boolean shouldConvertColumnToLower = entityField.getFilterValueGetter() == null;

    return shouldConvertColumnToLower
      ? toCaseInsensitiveCondition.apply(field, valueField(value, fieldCondition, entityType))
      : toCaseSensitiveCondition.apply(field, valueField(value.toLowerCase(), fieldCondition, entityType));
  }

  private static org.jooq.Field<Object> field(FieldCondition<?> condition, EntityType entityType) {
    return SqlFieldIdentificationUtils.getSqlFilterField(getFieldForFiltering(condition, entityType));
  }

  private static EntityDataType getFieldDataType(EntityType entityType, FieldCondition<?> fieldCondition) {
    return entityType.getColumns()
      .stream()
      .filter(col -> fieldCondition.field().getColumnName().equals(col.getName()))
      .map(Field::getDataType)
      .findFirst()
      .orElseThrow(() -> new FieldNotFoundException(entityType.getName(), fieldCondition.field()));
  }

  private static String getFieldDataTypeName(EntityType entityType, FieldCondition<?> fieldCondition) {
    return getFieldDataType(entityType, fieldCondition).getDataType();
  }

  private static String resolveArrayElementType(EntityType entityType, FieldCondition<?> condition) {
    EntityDataType fieldType = getFieldDataType(entityType, condition);

    if (fieldType instanceof ArrayType arrayType) {
      EntityDataType itemType = arrayType.getItemDataType();
      if (OBJECT_TYPE.equals(itemType.getDataType())) {
        return getFieldForFiltering(condition, entityType)
          .getDataType()
          .getDataType();
      }
      return itemType.getDataType();
    }

    if (fieldType instanceof JsonbArrayType jsonbArrayType) {
      return jsonbArrayType.getItemDataType().getDataType();
    }

    // Not a collection
    return null;
  }

  // Suppress the unchecked cast warning on the Class<T> cast below. We need the correct type there in order to get
  // a reasonable level of type-safety with the return type on this method
  @SuppressWarnings("unchecked")
  private static <T> org.jooq.Field<T> valueField(T value, FieldCondition<?> condition, EntityType entityType) {
    Field field = getField(condition, entityType);
    boolean inline = shouldInlineValue(entityType, condition, value);

    // ensure that UUIDs are cast properly; this also ensures that invalid UUIDs will be gracefully null'd
    // inside array fields (matching behavior for non-array fields)
    String filterFieldDataType = getFieldForFiltering(condition, entityType).getDataType().getDataType();
    if (RANGED_UUID_TYPE.equals(filterFieldDataType) || OPEN_UUID_TYPE.equals(filterFieldDataType)) {
      return (org.jooq.Field<T>) cast(value, UUID.class);
    }

    if (field.getValueFunction() != null) {
      if (inline) {
        return DSL.field(field.getValueFunction(), (Class<T>) value.getClass(), inline(value));
      } else {
        return DSL.field(field.getValueFunction(), (Class<T>) value.getClass(), DSL.param("value", value));
      }
    }
    return inline ? inline(value) : DSL.val(value);
  }

  private static org.jooq.Field<String> marcQueryValueField(Object value, FieldCondition<?> condition, EntityType entityType) {
    return valueField(value == null ? null : value.toString(), condition, entityType);
  }

  // Rejects '#' and spaces (only a backslash means blank, so a stored blank typed as such would silently mean
  // something else), then maps each backslash to the stored blank and builds the comparison value.
  private static org.jooq.Field<String> blankAwareValueField(String value, String storedBlank,
                                                             FieldCondition<?> condition, EntityType entityType) {
    if (value == null) {
      return valueField(null, condition, entityType);
    }
    if (value.chars().anyMatch(c -> c == '#' || Character.isWhitespace(c) || Character.isSpaceChar(c))) {
      throw new InvalidFqlException(
        condition.toString(),
        Map.of(condition.field().toString(), "Use \\ for a blank")
      );
    }
    return valueField(value.replace("\\", storedBlank), condition, entityType);
  }

  // Indicators: the public "blank" token and a backslash both map to the stored '#'.
  private static org.jooq.Field<String> indicatorValueField(Object value, FieldCondition<?> condition, EntityType entityType) {
    String resolved = Objects.toString(value, null);
    if ("blank".equalsIgnoreCase(resolved)) {
      return valueField(STORED_BLANK_HASH, condition, entityType);
    }
    return blankAwareValueField(resolved, STORED_BLANK_HASH, condition, entityType);
  }

  // Like indicatorValueField, but for byte positions: starts_with/contains apply only to ranges, and "blank" maps to
  // the stored blank on a single position and is rejected on a range. A backslash maps to '#' in the leader and to a
  // space in 006/007/008.
  private static org.jooq.Field<String> positionValueField(Object value, FieldCondition<?> condition,
                                                          EntityType entityType, MarcFieldName marcField) {
    boolean singlePosition = marcField.position().equals(marcField.endPosition());
    if (singlePosition && (condition instanceof StartsWithCondition || condition instanceof ContainsCondition)) {
      throw new InvalidFqlException(
        condition.toString(),
        Map.of(condition.field().toString(),
          "The starts_with and contains operators apply only to MARC position ranges, not single positions")
      );
    }
    String storedBlank = marcField.isLeader() ? STORED_BLANK_HASH : STORED_BLANK_SPACE;
    String resolved = Objects.toString(value, null);
    if ("blank".equalsIgnoreCase(resolved)) {
      if (!singlePosition) {
        throw new InvalidFqlException(
          condition.toString(),
          Map.of(condition.field().toString(),
            "The blank token applies only to single MARC positions; use \\ for each blank position in a range "
              + "(e.g. \\\\\\)")
        );
      }
      return valueField(storedBlank, condition, entityType);
    }
    return blankAwareValueField(resolved, storedBlank, condition, entityType);
  }

  private static Condition marcRowComparison(MarcQueryContext marcQueryContext,
                                             String operator,
                                             org.jooq.Field<String> valueField,
                                             boolean existsMatch) {
    return condition(marcQueryContext.existsClause(operator, existsMatch), valueField);
  }


  // Determine whether the value should be inlined in the generated SQL. Inlining certain values can provide a
  // performance benefit without much drawback.
  private static <T> boolean shouldInlineValue(EntityType entityType, FieldCondition<?> condition, T value) {
    var dataType = getFieldDataTypeName(entityType, condition);
    switch (dataType) {
      case STRING_TYPE:
        // inline small strings only, due to potential performance hit for large strings
        return value != null && value.toString().length() < INLINE_STRING_CHARACTER_LIMIT;

      case OPEN_UUID_TYPE,
           RANGED_UUID_TYPE,
           STRING_UUID_TYPE,
           DATE_TYPE,
           "enumType",
           "booleanType",
           "integerType",
           "numberType":
        return true;

      // Don't inline arrays or objects since there is very little benefit to doing so
      case ARRAY_TYPE,
           JSONB_ARRAY_TYPE,
           "objectType":
      default:
        return false;
    }
  }
}
