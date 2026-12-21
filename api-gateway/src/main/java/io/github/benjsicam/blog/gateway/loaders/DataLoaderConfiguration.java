package io.github.benjsicam.blog.gateway.loaders;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import io.github.benjsicam.blog.gateway.comments.CommentModel;
import io.github.benjsicam.blog.gateway.posts.PostModel;
import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.Queries;
import io.github.benjsicam.blog.gateway.users.UserModel;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.commons.BatchQuery;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc.UsersServiceBlockingStub;

import org.dataloader.DataLoaderOptions;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import reactor.core.publisher.Mono;

/**
 * Batches the calls that the fields of an operation make to the microservices: the authors of a page of posts take one
 * call to the users service, not one per post. Spring GraphQL gives each operation loaders of its own, so that nothing
 * one user loads is served to another; they batch but do not cache, so that a mutation's later fields, or a
 * subscription's later events, never see a record as it was before.
 */
@Configuration(proxyBeanMethods = false)
public class DataLoaderConfiguration {

    /**
     * The most keys one call to a microservice loads: the records of one page of a connection field, which is at most
     * MAX_PAGE_SIZE long. The microservices refuse a findManyBatch with more values than that.
     */
    public static final int MAX_BATCH_SIZE = Queries.MAX_PAGE_SIZE;

    private static final DataLoaderOptions OPTIONS = DataLoaderOptions.newOptions()
            .setCachingEnabled(false)
            .setMaxBatchSize(MAX_BATCH_SIZE)
            .build();

    public DataLoaderConfiguration(BatchLoaderRegistry registry, UsersServiceBlockingStub usersService,
            PostsServiceBlockingStub postsService, CommentsServiceBlockingStub commentsService) {

        registry.<String, UserModel>forName(Loaders.USERS).withOptions(OPTIONS).registerMappedBatchLoader(
                (ids, environment) -> Mono.fromCallable(() -> byId(
                        usersService.findMany(byIds(ids)).getEdgesList(),
                        edge -> UserModel.of(edge.getNode()), UserModel::id)));

        registry.<String, PostModel>forName(Loaders.POSTS).withOptions(OPTIONS).registerMappedBatchLoader(
                (ids, environment) -> Mono.fromCallable(() -> byId(
                        postsService.findMany(byIds(ids)).getEdgesList(),
                        edge -> PostModel.of(edge.getNode()), PostModel::id)));

        registry.<String, CommentModel>forName(Loaders.COMMENTS).withOptions(OPTIONS).registerMappedBatchLoader(
                (ids, environment) -> Mono.fromCallable(() -> byId(
                        commentsService.findMany(byIds(ids)).getEdgesList(),
                        edge -> CommentModel.of(edge.getNode()), CommentModel::id)));

        registry.<ConnectionKey, Connection<PostModel>>forName(Loaders.POSTS_BY_AUTHOR).withOptions(OPTIONS)
                .registerMappedBatchLoader((keys, environment) -> Mono.fromCallable(() -> byParent(keys,
                        (query, authors) -> postsService.findManyBatch(batch(query, "author", authors))
                                .getResultsList().stream().map(PostModel::connection).toList())));

        registry.<ConnectionKey, Connection<CommentModel>>forName(Loaders.COMMENTS_BY_AUTHOR).withOptions(OPTIONS)
                .registerMappedBatchLoader((keys, environment) -> Mono.fromCallable(() -> byParent(keys,
                        (query, authors) -> commentsService.findManyBatch(batch(query, "author", authors))
                                .getResultsList().stream().map(CommentModel::connection).toList())));

        registry.<ConnectionKey, Connection<CommentModel>>forName(Loaders.COMMENTS_BY_POST).withOptions(OPTIONS)
                .registerMappedBatchLoader((keys, environment) -> Mono.fromCallable(() -> byParent(keys,
                        (query, posts) -> commentsService.findManyBatch(batch(query, "post", posts))
                                .getResultsList().stream().map(CommentModel::connection).toList())));
    }

    /** One findMany call, {@code id in [...]}, for the records of a batch. */
    private static Query byIds(Set<String> ids) {
        return Query.newBuilder()
                .setWhere(Queries.json(Map.of("id", Map.of("in", ids))))
                .setTake(ids.size())
                .build();
    }

    /** The records found, by id: an id that is missing has no record (see Loaders). */
    private static <E, T> Map<String, T> byId(List<E> edges, Function<E, T> toModel, Function<T, String> idOf) {
        Map<String, T> found = new HashMap<>();
        for (E edge : edges) {
            T model = toModel.apply(edge);
            found.put(idOf.apply(model), model);
        }
        return found;
    }

    private static BatchQuery batch(Query query, String field, List<String> values) {
        return BatchQuery.newBuilder().setQuery(query).setField(field).addAllValues(values).build();
    }

    /** Loads the pages of the parents of each query with one call, which answers them in the order of the parents. */
    private static <T> Map<ConnectionKey, T> byParent(Set<ConnectionKey> keys, PageLoader<T> loader) {
        Map<Query, List<String>> parentsByQuery = new LinkedHashMap<>();
        for (ConnectionKey key : keys) {
            parentsByQuery.computeIfAbsent(key.query(), query -> new ArrayList<>()).add(key.parent());
        }
        Map<ConnectionKey, T> pages = new HashMap<>();
        for (Map.Entry<Query, List<String>> entry : parentsByQuery.entrySet()) {
            List<String> parents = entry.getValue();
            List<T> results = loader.load(entry.getKey(), parents);
            for (int i = 0; i < parents.size(); i++) {
                pages.put(new ConnectionKey(parents.get(i), entry.getKey()), results.get(i));
            }
        }
        return pages;
    }

    /** Loads the pages of some parents for one query, in the order of the parents. */
    @FunctionalInterface
    private interface PageLoader<T> {
        List<T> load(Query query, List<String> parents);
    }
}
