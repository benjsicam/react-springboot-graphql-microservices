package io.github.benjsicam.blog.gateway.graphql;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import graphql.ErrorType;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.InvalidSyntaxError;
import graphql.execution.AbortExecutionException;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters;
import graphql.execution.instrumentation.parameters.InstrumentationValidationParameters;
import graphql.language.Directive;
import graphql.language.Document;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.Node;
import graphql.language.NodeTraverser;
import graphql.language.NodeVisitorStub;
import graphql.language.OperationDefinition;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import graphql.parser.ParserOptions;
import graphql.util.TraversalControl;
import graphql.util.TraverserContext;
import graphql.validation.ValidationError;

/**
 * Bounds on the size of an operation, so that one request cannot make the gateway and the microservices do unbounded
 * work. With the page size limit of connection fields, they bound how many records one request can ask for. The
 * number of tokens is checked while the document is parsed (see {@link #PARSER_OPTIONS}); the rest before it is
 * validated. The messages name the limit that was exceeded, as in the other implementations of the blog.
 */
public class OperationLimits extends SimplePerformantInstrumentation {

    /** Lexical tokens in the document. */
    public static final int MAX_TOKENS = 1000;

    /** Nesting of selections, e.g. user { posts { edges { node { comments ... } } } }. */
    public static final int MAX_DEPTH = 10;

    public static final int MAX_ALIASES = 15;

    public static final int MAX_DIRECTIVES = 50;

    /** The parser options of an operation (see GraphQlRequestInterceptor), which stop parsing past MAX_TOKENS. */
    public static final ParserOptions PARSER_OPTIONS = ParserOptions.getDefaultOperationParserOptions()
            .transform(options -> options.maxTokens(MAX_TOKENS));

    @Override
    public InstrumentationContext<List<ValidationError>> beginValidation(InstrumentationValidationParameters parameters,
            InstrumentationState state) {
        check(parameters.getDocument());
        return super.beginValidation(parameters, state);
    }

    /** Refuses a document deeper than MAX_DEPTH, or with more aliases or directives than allowed. */
    static void check(Document document) {
        check("Query depth", MAX_DEPTH, depthOf(document));

        Counts counts = new Counts();
        new NodeTraverser().preOrder(counts, document.getDefinitions());
        check("Aliases", MAX_ALIASES, counts.aliases);
        check("Directives", MAX_DIRECTIVES, counts.directives);
    }

    /**
     * Words the error of a document that has too many tokens as the other limits are worded. graphql-java stops
     * parsing past {@link #MAX_TOKENS} and reports a syntax error of its own (in English: the gateway parses every
     * operation with an English locale, see GraphQlRequestInterceptor).
     */
    @Override
    public CompletableFuture<ExecutionResult> instrumentExecutionResult(ExecutionResult result,
            InstrumentationExecutionParameters parameters, InstrumentationState state) {
        if (result.getErrors().stream().noneMatch(OperationLimits::isTokenLimitError)) {
            return CompletableFuture.completedFuture(result);
        }
        List<GraphQLError> errors = new ArrayList<>();
        for (GraphQLError error : result.getErrors()) {
            errors.add(isTokenLimitError(error) ? limitError("Syntax Error: Token limit of " + MAX_TOKENS + " exceeded.")
                    : error);
        }
        return CompletableFuture.completedFuture(result.transform(builder -> builder.errors(errors)));
    }

    private static boolean isTokenLimitError(GraphQLError error) {
        return error instanceof InvalidSyntaxError && error.getMessage() != null
                && error.getMessage().contains("'grammar' tokens have been presented");
    }

    private static GraphQLError limitError(String message) {
        return GraphqlErrorBuilder.newError().message(message).errorType(ErrorType.ValidationError).build();
    }

    private static void check(String limit, int max, int found) {
        if (found > max) {
            String message = "Syntax Error: " + limit + " limit of " + max + " exceeded, found " + found + ".";
            throw new AbortExecutionException(List.of(limitError(message)));
        }
    }

    /** The deepest nesting of fields in any operation of the document, fragments included, introspection left out. */
    static int depthOf(Document document) {
        Map<String, FragmentDefinition> fragments = new HashMap<>();
        for (FragmentDefinition fragment : document.getDefinitionsOfType(FragmentDefinition.class)) {
            fragments.put(fragment.getName(), fragment);
        }
        int depth = 0;
        for (OperationDefinition operation : document.getDefinitionsOfType(OperationDefinition.class)) {
            depth = Math.max(depth, depthOf(operation.getSelectionSet(), fragments, new ArrayDeque<>()));
        }
        return depth;
    }

    private static int depthOf(SelectionSet selectionSet, Map<String, FragmentDefinition> fragments,
            Deque<String> spreading) {
        if (selectionSet == null) {
            return 0;
        }
        int depth = 0;
        for (Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field) {
                if (!field.getName().startsWith("__")) {
                    depth = Math.max(depth, 1 + depthOf(field.getSelectionSet(), fragments, spreading));
                }
            } else if (selection instanceof InlineFragment fragment) {
                depth = Math.max(depth, depthOf(fragment.getSelectionSet(), fragments, spreading));
            } else if (selection instanceof FragmentSpread spread) {
                FragmentDefinition fragment = fragments.get(spread.getName());
                // A fragment that spreads itself is left to validation, which refuses it
                if (fragment != null && !spreading.contains(spread.getName())) {
                    spreading.push(spread.getName());
                    depth = Math.max(depth, depthOf(fragment.getSelectionSet(), fragments, spreading));
                    spreading.pop();
                }
            }
        }
        return depth;
    }

    /** Counts the aliases and the directives of a document. */
    @SuppressWarnings("rawtypes") // graphql-java's visitor takes a raw TraverserContext<Node>
    private static final class Counts extends NodeVisitorStub {

        private int aliases;

        private int directives;

        @Override
        public TraversalControl visitField(Field node, TraverserContext<Node> context) {
            if (node.getAlias() != null) {
                aliases++;
            }
            return super.visitField(node, context);
        }

        @Override
        public TraversalControl visitDirective(Directive node, TraverserContext<Node> context) {
            directives++;
            return super.visitDirective(node, context);
        }
    }
}
