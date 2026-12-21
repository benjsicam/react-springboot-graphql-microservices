package io.github.benjsicam.blog.gateway.loaders;

import java.util.concurrent.CompletableFuture;

import graphql.schema.DataFetchingEnvironment;
import io.github.benjsicam.blog.gateway.comments.CommentModel;
import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.posts.PostModel;
import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.users.UserModel;
import io.github.benjsicam.blog.proto.commons.Query;

import org.dataloader.DataLoader;

/**
 * The data loaders of an operation (see DataLoaderConfiguration): the records it loads by id, and the connections it
 * loads for many parents at once.
 */
public final class Loaders {

    static final String USERS = "users";
    static final String POSTS = "posts";
    static final String COMMENTS = "comments";
    static final String POSTS_BY_AUTHOR = "postsByAuthor";
    static final String COMMENTS_BY_AUTHOR = "commentsByAuthor";
    static final String COMMENTS_BY_POST = "commentsByPost";

    private Loaders() {
    }

    /** A user, or NOT_FOUND. */
    public static CompletableFuture<UserModel> user(DataFetchingEnvironment environment, String id) {
        DataLoader<String, UserModel> loader = environment.getDataLoader(USERS);
        return loader.load(id).thenApply(Loaders::found);
    }

    /** A post, or NOT_FOUND. */
    public static CompletableFuture<PostModel> post(DataFetchingEnvironment environment, String id) {
        DataLoader<String, PostModel> loader = environment.getDataLoader(POSTS);
        return loader.load(id).thenApply(Loaders::found);
    }

    /** A comment, or NOT_FOUND. */
    public static CompletableFuture<CommentModel> comment(DataFetchingEnvironment environment, String id) {
        DataLoader<String, CommentModel> loader = environment.getDataLoader(COMMENTS);
        return loader.load(id).thenApply(Loaders::found);
    }

    /** The posts of an author, for a query. */
    public static CompletableFuture<Connection<PostModel>> postsByAuthor(DataFetchingEnvironment environment,
            String author, Query query) {
        DataLoader<ConnectionKey, Connection<PostModel>> loader = environment.getDataLoader(POSTS_BY_AUTHOR);
        return loader.load(new ConnectionKey(author, query));
    }

    /** The comments of an author, for a query. */
    public static CompletableFuture<Connection<CommentModel>> commentsByAuthor(DataFetchingEnvironment environment,
            String author, Query query) {
        DataLoader<ConnectionKey, Connection<CommentModel>> loader = environment.getDataLoader(COMMENTS_BY_AUTHOR);
        return loader.load(new ConnectionKey(author, query));
    }

    /** The comments of a post, for a query. */
    public static CompletableFuture<Connection<CommentModel>> commentsByPost(DataFetchingEnvironment environment,
            String post, Query query) {
        DataLoader<ConnectionKey, Connection<CommentModel>> loader = environment.getDataLoader(COMMENTS_BY_POST);
        return loader.load(new ConnectionKey(post, query));
    }

    /** A record that does not exist fails its own load with NOT_FOUND, as findUnique would. */
    private static <T> T found(T record) {
        if (record == null) {
            throw ApiException.notFound();
        }
        return record;
    }
}
