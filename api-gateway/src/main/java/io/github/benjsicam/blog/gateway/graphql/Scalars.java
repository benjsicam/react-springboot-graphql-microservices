package io.github.benjsicam.blog.gateway.graphql;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.IntValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import graphql.schema.GraphQLScalarType;

/**
 * The custom scalars of the schema, as the other implementations of the blog define them: DateTime (an RFC 3339
 * date-time, answered in UTC with milliseconds), EmailAddress (an address as the HTML spec defines a valid one) and
 * UnsignedInt (an integer of 0 or more).
 */
public final class Scalars {

    /** How the API writes a date-time: 2007-12-03T10:15:30.000Z. */
    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    // https://html.spec.whatwg.org/multipage/input.html#valid-e-mail-address
    private static final Pattern EMAIL = Pattern.compile(
            "^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
                    + "(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$");

    public static final GraphQLScalarType DATE_TIME = GraphQLScalarType.newScalar()
            .name("DateTime")
            .coercing(new DateTimeCoercing())
            .build();

    public static final GraphQLScalarType EMAIL_ADDRESS = GraphQLScalarType.newScalar()
            .name("EmailAddress")
            .coercing(new EmailAddressCoercing())
            .build();

    public static final GraphQLScalarType UNSIGNED_INT = GraphQLScalarType.newScalar()
            .name("UnsignedInt")
            .coercing(new UnsignedIntCoercing())
            .build();

    private Scalars() {
    }

    /** A date-time as the API writes it. */
    public static String formatDateTime(Instant instant) {
        return DATE_TIME_FORMAT.format(instant);
    }

    /** Takes an RFC 3339 date-time, with its offset: an Instant. */
    static Instant parseDateTime(String value) {
        return OffsetDateTime.parse(value).toInstant();
    }

    private static final class DateTimeCoercing implements Coercing<Instant, String> {

        @Override
        public String serialize(Object value, GraphQLContext context, Locale locale) {
            if (value instanceof Instant instant) {
                return formatDateTime(instant);
            }
            if (value instanceof OffsetDateTime dateTime) {
                return formatDateTime(dateTime.toInstant());
            }
            if (value instanceof String text) {
                try {
                    return formatDateTime(parseDateTime(text));
                } catch (DateTimeParseException e) {
                    throw new CoercingSerializeException("DateTime cannot represent an invalid date-time: " + text);
                }
            }
            throw new CoercingSerializeException("DateTime cannot represent " + value);
        }

        @Override
        public Instant parseValue(Object input, GraphQLContext context, Locale locale) {
            if (input instanceof String text) {
                try {
                    return parseDateTime(text);
                } catch (DateTimeParseException e) {
                    throw new CoercingParseValueException(
                            "DateTime cannot represent an invalid date-time-string " + text + ".");
                }
            }
            throw new CoercingParseValueException("DateTime cannot represent a non string value: " + input);
        }

        @Override
        public Instant parseLiteral(Value<?> input, CoercedVariables variables, GraphQLContext context,
                Locale locale) {
            if (input instanceof StringValue text) {
                try {
                    return parseDateTime(text.getValue());
                } catch (DateTimeParseException e) {
                    throw new CoercingParseLiteralException(
                            "DateTime cannot represent an invalid date-time-string " + text.getValue() + ".");
                }
            }
            throw new CoercingParseLiteralException("DateTime cannot represent a non string value");
        }

        @Override
        public Value<?> valueToLiteral(Object input, GraphQLContext context, Locale locale) {
            return StringValue.of(serialize(input, context, locale));
        }
    }

    private static final class EmailAddressCoercing implements Coercing<String, String> {

        @Override
        public String serialize(Object value, GraphQLContext context, Locale locale) {
            if (value instanceof String text && EMAIL.matcher(text).matches()) {
                return text;
            }
            throw new CoercingSerializeException("Value is not a valid email address: " + value);
        }

        @Override
        public String parseValue(Object input, GraphQLContext context, Locale locale) {
            if (input instanceof String text && EMAIL.matcher(text).matches()) {
                return text;
            }
            throw new CoercingParseValueException("Value is not a valid email address: " + input);
        }

        @Override
        public String parseLiteral(Value<?> input, CoercedVariables variables, GraphQLContext context,
                Locale locale) {
            if (input instanceof StringValue text && EMAIL.matcher(text.getValue()).matches()) {
                return text.getValue();
            }
            throw new CoercingParseLiteralException("Value is not a valid email address");
        }

        @Override
        public Value<?> valueToLiteral(Object input, GraphQLContext context, Locale locale) {
            return StringValue.of(serialize(input, context, locale));
        }
    }

    private static final class UnsignedIntCoercing implements Coercing<Integer, Integer> {

        @Override
        public Integer serialize(Object value, GraphQLContext context, Locale locale) {
            if (value instanceof Integer number && number >= 0) {
                return number;
            }
            throw new CoercingSerializeException("Value is not a non-negative number: " + value);
        }

        @Override
        public Integer parseValue(Object input, GraphQLContext context, Locale locale) {
            if (input instanceof Integer number && number >= 0) {
                return number;
            }
            throw new CoercingParseValueException("Value is not a non-negative number: " + input);
        }

        @Override
        public Integer parseLiteral(Value<?> input, CoercedVariables variables, GraphQLContext context,
                Locale locale) {
            if (input instanceof IntValue number && number.getValue().signum() >= 0
                    && number.getValue().bitLength() < Integer.SIZE) {
                return number.getValue().intValue();
            }
            throw new CoercingParseLiteralException("Value is not a non-negative number");
        }

        @Override
        public Value<?> valueToLiteral(Object input, GraphQLContext context, Locale locale) {
            return IntValue.of(serialize(input, context, locale));
        }
    }
}
