package io.github.benjsicam.blog.gateway.graphql;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import graphql.ParseAndValidate;
import graphql.language.AstPrinter;
import graphql.language.Document;
import graphql.language.FragmentDefinition;
import graphql.language.OperationDefinition;
import graphql.parser.Parser;
import graphql.parser.ParserEnvironment;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.validation.OperationValidationRule;
import graphql.validation.ValidationError;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

/** The sample operations offered for GraphiQL (examples.graphql) work against the schema, within the limits. */
class ExamplesTests {

    @Test
    void everySampleOperationIsValidAndWithinTheLimits() throws IOException {
        GraphQLSchema schema = schema();
        Document examples = Parser.parse(Files.readString(Path.of("examples.graphql")));
        List<FragmentDefinition> fragments = examples.getDefinitionsOfType(FragmentDefinition.class);
        List<OperationDefinition> operations = examples.getDefinitionsOfType(OperationDefinition.class);
        assertThat(operations).hasSizeGreaterThan(20);

        // Each operation is sent on its own, with the fragments it may use, and parsed as the gateway parses it
        for (OperationDefinition operation : operations) {
            Document.Builder alone = Document.newDocument().definition(operation);
            fragments.forEach(alone::definition);
            Document document = parseWithinLimits(AstPrinter.printAst(alone.build()));

            List<ValidationError> errors = ParseAndValidate.validate(schema, document,
                    rule -> rule != OperationValidationRule.NO_UNUSED_FRAGMENTS, Locale.ENGLISH);
            assertThat(errors).as(operation.getName()).isEmpty();
            assertThatNoException().as(operation.getName()).isThrownBy(() -> OperationLimits.check(document));
        }
    }

    private static Document parseWithinLimits(String text) {
        return new Parser().parseDocument(ParserEnvironment.newParserEnvironment()
                .document(text)
                .parserOptions(OperationLimits.PARSER_OPTIONS)
                .build());
    }

    private static GraphQLSchema schema() throws IOException {
        try (InputStream schema = ExamplesTests.class.getResourceAsStream("/graphql/schema.graphqls")) {
            String text = new String(schema.readAllBytes(), StandardCharsets.UTF_8);
            RuntimeWiring wiring = RuntimeWiring.newRuntimeWiring()
                    .scalar(Scalars.DATE_TIME)
                    .scalar(Scalars.EMAIL_ADDRESS)
                    .scalar(Scalars.UNSIGNED_INT)
                    .type("SearchResult", type -> type.typeResolver(environment -> null))
                    .build();
            return new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(text), wiring);
        }
    }
}
