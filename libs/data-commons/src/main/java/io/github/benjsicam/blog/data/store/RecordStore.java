package io.github.benjsicam.blog.data.store;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import io.github.benjsicam.blog.data.cache.EntityCache;
import io.github.benjsicam.blog.data.paging.Cursors;
import io.github.benjsicam.blog.data.paging.Page;
import io.github.benjsicam.blog.data.paging.PageInfo;
import io.github.benjsicam.blog.data.query.Direction;
import io.github.benjsicam.blog.data.query.Field;
import io.github.benjsicam.blog.data.query.InvalidQueryException;
import io.github.benjsicam.blog.data.query.Order;
import io.github.benjsicam.blog.data.query.QueryArgs;
import io.github.benjsicam.blog.data.query.WhereTranslator;
import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.grpc.ServiceException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaDelete;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The records of one table, as the services' Prisma-style RPCs read and write them: pages of records found with a
 * where input and an orderBy, lookups by id through the {@link EntityCache}, counts, and writes that uncache what they
 * change. Each service extends it with how its entity becomes its gRPC message, and with its writes.
 *
 * @param <E> the JPA entity
 * @param <M> the gRPC message of a record
 */
public abstract class RecordStore<E extends RecordEntity, M extends Message> {

    /** The page size of a findMany that asks for none. */
    public static final int DEFAULT_PAGE_SIZE = 25;

    /** The most values one findManyBatch takes: as many as the gateway's DataLoaders put in one batch. */
    public static final int MAX_BATCH_SIZE = 100;

    /** How many records deleteMany looks up, uncaches and deletes at a time. */
    public static final int DELETE_BATCH_SIZE = 1000;

    private static final String ID = "id";

    protected final EntityManager entityManager;

    protected final EntityCache cache;

    protected final TransactionTemplate transactions;

    private final TransactionTemplate readOnlyTransactions;

    private final Class<E> entityType;

    private final String cacheName;

    private final Set<String> hiddenFields;

    private final WhereTranslator where;

    /**
     * @param cacheName the name of the records in the cache's keys, such as "user"
     * @param fields the fields that queries may filter, sort and select by
     * @param hiddenFields the fields that are returned only when a select asks for them, and never cached
     */
    protected RecordStore(Class<E> entityType, String cacheName, List<Field> fields, Set<String> hiddenFields,
            EntityManager entityManager, PlatformTransactionManager transactionManager, EntityCache cache) {
        this.entityType = entityType;
        this.cacheName = cacheName;
        this.hiddenFields = Set.copyOf(hiddenFields);
        this.where = new WhereTranslator(fields);
        this.entityManager = entityManager;
        this.cache = cache;
        this.transactions = new TransactionTemplate(transactionManager);
        this.readOnlyTransactions = new TransactionTemplate(transactionManager);
        this.readOnlyTransactions.setReadOnly(true);
    }

    /** The message of a record, with the fields of the selection. */
    protected abstract M toMessage(E entity, Selection selection);

    /** A builder of the record's message, which cached JSON is read into. */
    protected abstract Message.Builder newMessageBuilder();

    /** The id of a record's message. */
    protected abstract String idOf(M message);

    /**
     * A page of records. A lookup by ids only, as the gateway's DataLoaders send ({@code where} is exactly
     * {@code {"id": {"in": [...]}}}, with no select, orderBy or cursor, and a page that holds every id), reads through the
     * cache.
     */
    public Page<M> findMany(QueryArgs args) {
        List<String> ids = idLookup(args);
        if (ids != null) {
            List<M> records = new ArrayList<>(readThroughCache(ids).values());
            // In id order, as the database would sort them
            records.sort((a, b) -> idOf(a).compareTo(idOf(b)));
            return Page.of(records, this::idOf, false, false);
        }

        Selection selection = args.select().isEmpty() ? Selection.allBut(hiddenFields) : selectionOf(args.select());
        return readOnlyTransactions.execute(status -> paginate(args)).map(entity -> toMessage(entity, selection));
    }

    /**
     * A page per value, in the order of the values: the same query, with its where ANDed with {@code field} equal to
     * the value. The gateway loads the related records of many parents this way, such as the posts of many authors.
     */
    public List<Page<M>> findManyBatch(QueryArgs args, String field, List<String> values) {
        if (field == null || field.isEmpty()) {
            throw new InvalidQueryException(ErrorMessages.FIELD_REQUIRED);
        }
        if (values.size() > MAX_BATCH_SIZE) {
            throw new InvalidQueryException(ErrorMessages.BATCH_TOO_LARGE.formatted(MAX_BATCH_SIZE));
        }
        where.field(field);

        List<Page<M>> pages = new ArrayList<>();
        for (String value : values) {
            Map<String, Object> byParent = new LinkedHashMap<>();
            byParent.put(field, value);
            Map<String, Object> combined = args.where().isEmpty() ? byParent
                    : Map.of("AND", List.of(byParent, args.where()));
            pages.add(findMany(args.withWhere(combined)));
        }
        return pages;
    }

    /** The record of this id, without its hidden fields, from the cache when it holds it. */
    public Optional<M> findUnique(String id) {
        UUID uuid = parseId(id);
        return Optional.ofNullable(readThroughCache(List.of(uuid.toString())).get(uuid.toString()));
    }

    /** The first record a where input finds: every field, or those of the select. Never from the cache. */
    public Optional<M> findFirst(Map<String, Object> filter, List<String> select) {
        Selection selection = select.isEmpty() ? Selection.all() : selectionOf(select);
        return readOnlyTransactions.execute(status -> {
            CriteriaBuilder cb = entityManager.getCriteriaBuilder();
            CriteriaQuery<E> query = cb.createQuery(entityType);
            Root<E> root = query.from(entityType);
            query.select(root).where(where.toPredicate(filter, root, cb));
            List<E> found = entityManager.createQuery(query).setMaxResults(1).getResultList();
            return found.stream().findFirst().map(entity -> toMessage(entity, selection));
        });
    }

    public long count(Map<String, Object> filter) {
        return readOnlyTransactions.execute(status -> {
            CriteriaBuilder cb = entityManager.getCriteriaBuilder();
            CriteriaQuery<Long> query = cb.createQuery(Long.class);
            Root<E> root = query.from(entityType);
            query.select(cb.count(root)).where(where.toPredicate(filter, root, cb));
            return entityManager.createQuery(query).getSingleResult();
        });
    }

    /** Saves a new record, and returns it without its hidden fields. */
    protected M create(E entity) {
        E saved = transactions.execute(status -> {
            entityManager.persist(entity);
            entityManager.flush();
            return entity;
        });
        return toMessage(saved, Selection.allBut(hiddenFields));
    }

    /**
     * Applies changes to the record of this id, which also moves its updatedAt and increments its version, and returns
     * it without its hidden fields. NOT_FOUND when there is no such record.
     */
    protected M update(String id, Consumer<E> changes) {
        UUID uuid = parseId(id);
        if (findById(uuid) == null) {
            throw ServiceException.notFound();
        }
        return cache.write(cacheName, List.of(uuid.toString()), () -> transactions.execute(status -> {
            E entity = entityManager.find(entityType, uuid);
            if (entity == null) {
                throw ServiceException.notFound();
            }
            changes.accept(entity);
            entity.touch();
            entityManager.flush();
            return toMessage(entity, Selection.allBut(hiddenFields));
        }));
    }

    /**
     * Deletes the records a where input finds, and returns how many. In batches, each looking its ids up first, so
     * that it uncaches exactly the records it deletes; until a batch is not full.
     */
    public int deleteMany(Map<String, Object> filter) {
        if (filter.isEmpty()) {
            throw new InvalidQueryException(ErrorMessages.WHERE_REQUIRED);
        }

        int deleted = 0;
        while (true) {
            List<UUID> ids = readOnlyTransactions.execute(status -> findIds(filter, DELETE_BATCH_SIZE));
            if (ids.isEmpty()) {
                return deleted;
            }

            List<String> keys = ids.stream().map(UUID::toString).toList();
            int count = cache.write(cacheName, keys, () -> transactions.execute(status -> {
                CriteriaBuilder cb = entityManager.getCriteriaBuilder();
                CriteriaDelete<E> delete = cb.createCriteriaDelete(entityType);
                Root<E> root = delete.from(entityType);
                delete.where(where.toPredicate(filter, root, cb), root.get(ID).in(ids));
                return entityManager.createQuery(delete).executeUpdate();
            }));
            deleted += count;

            if (ids.size() < DELETE_BATCH_SIZE) {
                return deleted;
            }
        }
    }

    /** The ids of up to {@code limit} records that a where input finds. */
    protected List<UUID> findIds(Map<String, Object> filter, int limit) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<UUID> query = cb.createQuery(UUID.class);
        Root<E> root = query.from(entityType);
        query.select(root.get(ID)).where(where.toPredicate(filter, root, cb));
        return entityManager.createQuery(query).setMaxResults(limit).getResultList();
    }

    /** The record of this id, from the database. */
    protected E findById(UUID id) {
        return readOnlyTransactions.execute(status -> entityManager.find(entityType, id));
    }

    /** A record's id from a caller: INVALID_ARGUMENT when it is not a UUID. */
    protected static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException exception) {
            throw new InvalidQueryException(ErrorMessages.INVALID_DATA);
        }
    }

    private Map<String, M> readThroughCache(List<String> ids) {
        Map<String, String> json = cache.readMany(cacheName, ids, this::loadAsJson);
        Map<String, M> records = new LinkedHashMap<>();
        json.forEach((id, value) -> records.put(id, parse(value)));
        return records;
    }

    private Map<String, String> loadAsJson(List<String> ids) {
        List<UUID> uuids = ids.stream().map(RecordStore::parseId).toList();
        List<E> entities = readOnlyTransactions.execute(status -> {
            CriteriaBuilder cb = entityManager.getCriteriaBuilder();
            CriteriaQuery<E> query = cb.createQuery(entityType);
            Root<E> root = query.from(entityType);
            query.select(root).where(root.get(ID).in(uuids));
            return entityManager.createQuery(query).getResultList();
        });

        Selection selection = Selection.allBut(hiddenFields);
        Map<String, String> json = new LinkedHashMap<>();
        for (E entity : entities) {
            json.put(entity.getId().toString(), print(toMessage(entity, selection)));
        }
        return json;
    }

    /**
     * Relay-style cursor pagination: the records are ordered by the requested fields and then by id, so that the order
     * is stable and the cursor (the record's id) is unique. A page after a cursor takes the records that come after
     * the cursor's record in that order, and a page before it the ones that come before; one extra record tells
     * whether another page exists in the direction of travel.
     */
    private Page<E> paginate(QueryArgs args) {
        int take = args.take() > 0 ? args.take() : DEFAULT_PAGE_SIZE;

        List<Order> orders = new ArrayList<>();
        for (Order order : args.orderBy()) {
            where.field(order.field());
            orders.add(order);
        }
        if (orders.stream().noneMatch(order -> order.field().equals(ID))) {
            orders.add(new Order(ID, Direction.ASC));
        }

        boolean backward = args.after() == null && args.before() != null;
        String cursor = args.after() != null ? args.after() : args.before();
        List<Order> travel = backward ? reverse(orders) : orders;

        Map<String, Object> cursorValues = null;
        if (cursor != null) {
            cursorValues = valuesAt(parseCursor(cursor), orders);
            if (cursorValues == null) {
                // A cursor whose record is gone has nothing after it (or before it)
                return new Page<>(List.of(), new PageInfo("", "", backward, !backward));
            }
        }

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<E> query = cb.createQuery(entityType);
        Root<E> root = query.from(entityType);

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(where.toPredicate(args.where(), root, cb));
        if (cursorValues != null) {
            predicates.add(after(travel, cursorValues, root, cb));
        }

        query.select(root).where(predicates.toArray(new Predicate[0])).orderBy(travel.stream()
                .map(order -> order.direction() == Direction.ASC ? cb.asc(root.get(order.field()))
                        : cb.desc(root.get(order.field())))
                .toList());

        List<E> rows = new ArrayList<>(entityManager.createQuery(query).setMaxResults(take + 1).getResultList());
        boolean more = rows.size() > take;
        if (more) {
            rows.remove(rows.size() - 1);
        }
        if (backward) {
            Collections.reverse(rows);
        }

        boolean hasNextPage = backward || more;
        boolean hasPreviousPage = backward ? more : args.after() != null;
        return Page.of(rows, entity -> entity.getId().toString(), hasNextPage, hasPreviousPage);
    }

    /**
     * The records after the cursor's in this order: for some field, equal to the cursor's in every field before it,
     * and after it in that one. Nulls sort as PostgreSQL sorts them by default: last when ascending, first when
     * descending.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Predicate after(List<Order> orders, Map<String, Object> cursor, Root<E> root, CriteriaBuilder cb) {
        List<Predicate> alternatives = new ArrayList<>();
        List<Predicate> equalSoFar = new ArrayList<>();

        for (Order order : orders) {
            Path path = root.get(order.field());
            Comparable value = (Comparable) cursor.get(order.field());

            Predicate pastIt;
            if (order.direction() == Direction.ASC) {
                pastIt = value == null ? cb.disjunction() : cb.or(cb.greaterThan(path, value), cb.isNull(path));
            } else {
                pastIt = value == null ? cb.isNotNull(path) : cb.lessThan(path, value);
            }

            List<Predicate> alternative = new ArrayList<>(equalSoFar);
            alternative.add(pastIt);
            alternatives.add(cb.and(alternative.toArray(new Predicate[0])));

            equalSoFar.add(value == null ? cb.isNull(path) : cb.equal(path, value));
        }
        return cb.or(alternatives.toArray(new Predicate[0]));
    }

    /** The values of the ordered fields of the cursor's record, or null when it no longer exists. */
    private Map<String, Object> valuesAt(UUID id, List<Order> orders) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<E> root = query.from(entityType);
        List<jakarta.persistence.criteria.Selection<?>> fields = new ArrayList<>();
        for (Order order : orders) {
            fields.add(root.get(order.field()).alias(order.field()));
        }
        query.select(cb.tuple(fields)).where(cb.equal(root.get(ID), id));

        List<Tuple> found = entityManager.createQuery(query).getResultList();
        if (found.isEmpty()) {
            return null;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (Order order : orders) {
            values.put(order.field(), found.get(0).get(order.field()));
        }
        return values;
    }

    private Selection selectionOf(List<String> select) {
        Set<String> fields = new LinkedHashSet<>();
        for (String field : select) {
            fields.add(where.field(field).name());
        }
        return Selection.only(new HashSet<>(fields));
    }

    /**
     * The ids of a findMany that only looks records up by id, or null for any other: see {@link #findMany}.
     */
    private static List<String> idLookup(QueryArgs args) {
        if (!args.select().isEmpty() || !args.orderBy().isEmpty() || args.before() != null || args.after() != null) {
            return null;
        }
        Map<String, Object> filter = args.where();
        if (filter.size() != 1 || !(filter.get(ID) instanceof Map<?, ?> idFilter) || idFilter.size() != 1
                || !(idFilter.get("in") instanceof List<?> list)) {
            return null;
        }

        Set<String> ids = new LinkedHashSet<>();
        for (Object id : list) {
            if (!(id instanceof String text)) {
                return null;
            }
            ids.add(parseId(text).toString());
        }
        int take = args.take() > 0 ? args.take() : DEFAULT_PAGE_SIZE;
        return ids.size() <= take ? List.copyOf(ids) : null;
    }

    private static UUID parseCursor(String cursor) {
        try {
            return UUID.fromString(Cursors.decode(cursor));
        } catch (IllegalArgumentException exception) {
            throw new InvalidQueryException(ErrorMessages.INVALID_CURSOR);
        }
    }

    private static List<Order> reverse(List<Order> orders) {
        return orders.stream().map(Order::reversed).toList();
    }

    private String print(M message) {
        try {
            return JsonFormat.printer().omittingInsignificantWhitespace().print(message);
        } catch (InvalidProtocolBufferException exception) {
            throw new IllegalStateException("A record could not be written as JSON", exception);
        }
    }

    @SuppressWarnings("unchecked")
    private M parse(String json) {
        Message.Builder builder = newMessageBuilder();
        try {
            JsonFormat.parser().ignoringUnknownFields().merge(json, builder);
        } catch (InvalidProtocolBufferException exception) {
            throw new IllegalStateException("A cached record could not be read", exception);
        }
        return (M) builder.build();
    }

    /** The ids of these records, as strings. */
    protected static List<String> keys(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).toList();
    }
}
