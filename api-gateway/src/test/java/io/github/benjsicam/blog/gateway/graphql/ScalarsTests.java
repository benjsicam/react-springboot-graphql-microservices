package io.github.benjsicam.blog.gateway.graphql;

import java.time.Instant;
import java.util.Locale;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.IntValue;
import graphql.language.StringValue;
import graphql.schema.CoercingParseValueException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScalarsTests {

    private static final GraphQLContext CONTEXT = GraphQLContext.getDefault();

    @Test
    void dateTimesAreWrittenInUtcWithMilliseconds() {
        Object written = Scalars.DATE_TIME.getCoercing().serialize(Instant.parse("2026-12-21T08:30:00Z"), CONTEXT,
                Locale.ROOT);

        assertThat(written).isEqualTo("2026-12-21T08:30:00.000Z");
    }

    @Test
    void dateTimesAreReadWithAnyOffset() {
        Object read = Scalars.DATE_TIME.getCoercing().parseValue("2026-12-21T16:30:00+08:00", CONTEXT, Locale.ROOT);
        Object literal = Scalars.DATE_TIME.getCoercing().parseLiteral(new StringValue("2026-12-21T08:30:00Z"),
                CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT);

        assertThat(read).isEqualTo(Instant.parse("2026-12-21T08:30:00Z"));
        assertThat(literal).isEqualTo(read);
        assertThatThrownBy(() -> Scalars.DATE_TIME.getCoercing().parseValue("yesterday", CONTEXT, Locale.ROOT))
                .isInstanceOf(CoercingParseValueException.class);
    }

    @Test
    void emailAddressesFollowTheHtmlSpec() {
        assertThat(Scalars.EMAIL_ADDRESS.getCoercing().parseValue("alice@example.com", CONTEXT, Locale.ROOT))
                .isEqualTo("alice@example.com");
        assertThatThrownBy(() -> Scalars.EMAIL_ADDRESS.getCoercing().parseValue("alice", CONTEXT, Locale.ROOT))
                .isInstanceOf(CoercingParseValueException.class);
        assertThatThrownBy(() -> Scalars.EMAIL_ADDRESS.getCoercing().parseValue("a b@example.com", CONTEXT,
                Locale.ROOT)).isInstanceOf(CoercingParseValueException.class);
    }

    @Test
    void unsignedIntsAreNeverNegative() {
        assertThat(Scalars.UNSIGNED_INT.getCoercing().parseValue(30, CONTEXT, Locale.ROOT)).isEqualTo(30);
        assertThat(Scalars.UNSIGNED_INT.getCoercing().parseLiteral(new IntValue(java.math.BigInteger.ZERO),
                CoercedVariables.emptyVariables(), CONTEXT, Locale.ROOT)).isEqualTo(0);
        assertThatThrownBy(() -> Scalars.UNSIGNED_INT.getCoercing().parseValue(-1, CONTEXT, Locale.ROOT))
                .isInstanceOf(CoercingParseValueException.class);
    }
}
