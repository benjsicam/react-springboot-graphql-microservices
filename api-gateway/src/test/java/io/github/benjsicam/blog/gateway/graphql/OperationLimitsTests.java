package io.github.benjsicam.blog.gateway.graphql;

import graphql.parser.Parser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OperationLimitsTests {

    @Test
    void depthCountsEveryLevelOfFields() {
        assertThat(OperationLimits.depthOf(Parser.parse("{ me { id } }"))).isEqualTo(2);
        assertThat(OperationLimits.depthOf(Parser.parse("{ posts { edges { node { id } } } }"))).isEqualTo(4);
    }

    @Test
    void depthFollowsFragmentsAndLeavesIntrospectionOut() {
        String query = """
                query { posts { ...Edges } __schema { types { fields { type { name } } } } }
                fragment Edges on PostsConnection { edges { node { ... on Post { author { id } } } } }""";

        assertThat(OperationLimits.depthOf(Parser.parse(query))).isEqualTo(5);
    }

    @Test
    void aFragmentThatSpreadsItselfDoesNotLoop() {
        String query = """
                query { me { ...Me } }
                fragment Me on User { id ...Me }""";

        assertThat(OperationLimits.depthOf(Parser.parse(query))).isEqualTo(2);
    }
}
