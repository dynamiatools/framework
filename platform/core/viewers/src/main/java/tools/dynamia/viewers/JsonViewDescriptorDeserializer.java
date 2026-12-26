/*
 * Copyright (C) 2023 Dynamia Soluciones IT S.A.S - NIT 900302344-1
 * Colombia / South America
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package tools.dynamia.viewers;


import com.fasterxml.jackson.annotation.JsonIgnore;
import tools.dynamia.commons.DateTimeUtils;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.logger.LoggingService;
import tools.dynamia.commons.logger.SLF4JLoggingService;
import tools.dynamia.commons.reflect.PropertyInfo;
import tools.dynamia.commons.reflect.ReflectionException;
import tools.dynamia.domain.Reference;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.domain.util.DomainUtils;
import tools.dynamia.viewers.util.Viewers;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.util.StdDateFormat;

import java.math.BigDecimal;
import java.text.ParsePosition;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.util.stream.Collectors;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public class JsonViewDescriptorDeserializer extends StdDeserializer<Object> {

    private final ViewDescriptor viewDescriptor;
    private static final LoggingService LOGGER = new SLF4JLoggingService(JsonViewDescriptorDeserializer.class);

    private static final Map<Class<?>, Function<JsonNode, Object>> TYPE_EXTRACTORS = new HashMap<>();
    private static final Map<Class<?>, ViewDescriptor> DESCRIPTOR_CACHE = new ConcurrentHashMap<>();

    static {
        TYPE_EXTRACTORS.put(String.class, JsonNode::stringValue);
        TYPE_EXTRACTORS.put(Long.class, JsonNode::longValue);
        TYPE_EXTRACTORS.put(long.class, JsonNode::longValue);
        TYPE_EXTRACTORS.put(Integer.class, JsonNode::intValue);
        TYPE_EXTRACTORS.put(int.class, JsonNode::intValue);
        TYPE_EXTRACTORS.put(Float.class, JsonNode::floatValue);
        TYPE_EXTRACTORS.put(float.class, JsonNode::floatValue);
        TYPE_EXTRACTORS.put(Double.class, JsonNode::doubleValue);
        TYPE_EXTRACTORS.put(double.class, JsonNode::doubleValue);
        TYPE_EXTRACTORS.put(BigDecimal.class, JsonNode::decimalValue);
        TYPE_EXTRACTORS.put(Boolean.class, JsonNode::asBoolean);
        TYPE_EXTRACTORS.put(boolean.class, JsonNode::asBoolean);
        TYPE_EXTRACTORS.put(Short.class, node -> (short) node.intValue());
        TYPE_EXTRACTORS.put(short.class, node -> (short) node.intValue());
        TYPE_EXTRACTORS.put(java.math.BigInteger.class, JsonNode::bigIntegerValue);
        TYPE_EXTRACTORS.put(java.util.UUID.class, node -> java.util.UUID.fromString(node.stringValue()));
    }

    public JsonViewDescriptorDeserializer(ViewDescriptor viewDescriptor) {
        this(viewDescriptor, Object.class);
    }

    public JsonViewDescriptorDeserializer(ViewDescriptor viewDescriptor, Class<Object> t) {
        super(t);
        this.viewDescriptor = viewDescriptor;
    }

    @Override
    public Object deserialize(JsonParser jp, DeserializationContext ctxt) {
        JsonNode node = jp.readValueAsTree();
        return parseNode(viewDescriptor.getBeanClass(), node, viewDescriptor);
    }

    private Object parseNode(Class<?> type, JsonNode node, ViewDescriptor descriptor) {
        Object object = ObjectOperations.newInstance(type);

        // Group fields by their root prefix (part before the first dot).
        // Fields without a dot are stored under their own name as key.
        Map<String, List<Field>> groups = new LinkedHashMap<>();
        for (Field field : Viewers.getFields(descriptor)) {
            String name = field.getName();
            String root = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
            groups.computeIfAbsent(root, k -> new ArrayList<>()).add(field);
        }

        for (Map.Entry<String, List<Field>> entry : groups.entrySet()) {
            List<Field> groupFields = entry.getValue();
            JsonNode rootNode = node.get(entry.getKey());
            if (rootNode != null && applyEmbedded(descriptor, object, entry.getKey(), rootNode)) {
                continue;
            }
            boolean isPathGroup = groupFields.size() > 1 || groupFields.getFirst().getName().contains(".");

            if (isPathGroup) {
                // Navigate the JsonNode by root key and recursively set nested values
                JsonNode groupNode = node.get(entry.getKey());
                if (groupNode != null) {
                    deserializePathGroup(object, groupFields, entry.getKey(), groupNode);
                }
            } else {
                Field field = groupFields.getFirst();
                PropertyInfo fieldInfo = field.getPropertyInfo();
                if (fieldInfo == null || fieldInfo.isAnnotationPresent(JsonIgnore.class) || isTenantField(field.getName())) {
                    continue;
                }
                JsonNode fieldNode = node.get(field.getName());
                if (fieldNode == null) {
                    continue;
                }
                if (fieldInfo.isCollection()) {
                    processCollectionField(object, field, fieldInfo, fieldNode, type);
                } else {
                    setSimpleField(object, field, fieldInfo, fieldNode);
                }
            }
        }
        return object;
    }

    /**
     * Recursively traverses a group of dot-path fields and sets their values on the target object.
     * <p>
     * For example, given fields {@code category.id}, {@code category.name}, {@code category.type.name}
     * and a {@code groupNode} that is the {@code "category"} JSON object, this method:
     * <ul>
     *   <li>Sets {@code object.category.id} from {@code groupNode.id}</li>
     *   <li>Sets {@code object.category.name} from {@code groupNode.name}</li>
     *   <li>Recurses into {@code groupNode.type} for {@code category.type.name}</li>
     * </ul>
     *
     * @param object      the root bean being populated
     * @param fields      fields whose names start with the current prefix (full original dot-path names)
     * @param prefix      the dot-path prefix consumed so far (e.g. {@code "category"})
     * @param currentNode the JsonNode corresponding to {@code prefix}
     */
    private void deserializePathGroup(Object object, List<Field> fields, String prefix, JsonNode currentNode) {
        // Separate leaf fields from those that need another level of nesting.
        // We strip the current prefix (e.g. "category") using its length to correctly
        // handle out-of-order fields and deep paths regardless of dot position.
        Map<String, List<Field>> subGroups = new LinkedHashMap<>();
        List<Field> leafFields = new ArrayList<>();

        for (Field field : fields) {
            String fullName = field.getName();
            // Strip the current prefix: "category.type.name" with prefix "category" → "type.name"
            String remainder = fullName.length() > prefix.length() + 1
                    ? fullName.substring(prefix.length() + 1)
                    : fullName;
            if (remainder.contains(".")) {
                // Still nested — group by the next segment (e.g. "type" from "type.name")
                String nextRoot = remainder.substring(0, remainder.indexOf('.'));
                subGroups.computeIfAbsent(nextRoot, k -> new ArrayList<>()).add(field);
            } else {
                // Leaf at this level (e.g. "id", "name")
                leafFields.add(field);
            }
        }

        // Set leaf values using the full dot-path on the root object
        for (Field field : leafFields) {
            String fullName = field.getName();  // e.g. "category.id"
            // The JSON key is the last segment of the full path
            String subName = fullName.contains(".") ? fullName.substring(fullName.lastIndexOf('.') + 1) : fullName;
            PropertyInfo fieldInfo = field.getPropertyInfo();
            if (fieldInfo == null || fieldInfo.isAnnotationPresent(JsonIgnore.class)) {
                continue;
            }
            JsonNode leafNode = currentNode.get(subName);
            if (leafNode == null) {
                continue;
            }
            Object fieldValue = getNodeValue(fieldInfo, leafNode, formatOf(field));
            try {
                // invokeSetMethod supports dot-notation and auto-creates null intermediate objects
                ObjectOperations.invokeSetMethod(object, fullName, fieldValue);
            } catch (ReflectionException e) {
                LOGGER.warn("Cannot parse json path field " + fullName + " = " + fieldValue + ": " + e.getMessage());
            }
        }

        // Recurse into sub-groups, passing the extended prefix and the matching sub-node
        for (Map.Entry<String, List<Field>> sub : subGroups.entrySet()) {
            String nextRoot = sub.getKey();
            JsonNode subNode = currentNode.get(nextRoot);
            if (subNode != null) {
                deserializePathGroup(object, sub.getValue(), prefix + "." + nextRoot, subNode);
            }
        }
    }

    private void processCollectionField(Object object, Field field, PropertyInfo fieldInfo,
                                        JsonNode fieldNode, Class<?> parentType) {
        Collection<Object> collection = getOrCreateCollection(object, fieldInfo);
        if (isReferenceCollection(field, fieldInfo, parentType)) {
            replaceWithReferences(collection, fieldInfo.getGenericType(), fieldNode);
            return;
        }
        ViewDescriptor collectionDescriptor = resolveCollectionDescriptor(fieldInfo.getGenericType());
        String parentName = resolveParentName(field, fieldInfo, parentType);

        for (JsonNode child : fieldNode) {
            Object item = parseNode(fieldInfo.getGenericType(), child, collectionDescriptor);
            ObjectOperations.invokeSetMethod(item, parentName, object);
            collection.add(item);
        }
    }

    /**
     * A collection of references (e.g. a many-to-many {@code Set<Genre>}) holds entities that already exist and have no
     * property pointing back to the owner, unlike the items of a one-to-many detail that are created with their parent.
     */
    private boolean isReferenceCollection(Field field, PropertyInfo fieldInfo, Class<?> parentType) {
        Class<?> itemType = fieldInfo.getGenericType();
        if (field.getParams().get("parentName") != null || itemType == null || !DomainUtils.isEntity(itemType)) {
            return false;
        }
        return ObjectOperations.getPropertiesInfo(itemType).stream()
                .noneMatch(info -> ObjectOperations.isAssignable(info.getType(), parentType));
    }

    /**
     * Makes the collection hold exactly the existing entities referenced by the {@code id} of each JSON item.
     */
    private void replaceWithReferences(Collection<Object> collection, Class<?> itemType, JsonNode fieldNode) {
        List<Object> references = new ArrayList<>();
        for (JsonNode child : fieldNode) {
            JsonNode id = child.get("id");
            if (id != null && !id.isNull()) {
                Object reference = DomainUtils.lookupCrudService().find(itemType, id.asLong());
                if (reference != null) {
                    references.add(reference);
                }
            }
        }
        collection.clear();
        collection.addAll(references);
    }

    @SuppressWarnings("unchecked")
    private Collection<Object> getOrCreateCollection(Object object, PropertyInfo fieldInfo) {
        Collection<Object> collection = (Collection<Object>) ObjectOperations.invokeGetMethod(object, fieldInfo);
        if (collection == null) {
            collection = createEmptyCollection(fieldInfo.getType());
            ObjectOperations.setFieldValue(fieldInfo, object, collection);
        }
        return collection;
    }

    @SuppressWarnings("unchecked")
    private Collection<Object> createEmptyCollection(Class<?> type) {
        if (type == List.class) return new ArrayList<>();
        if (type == Set.class) return new HashSet<>();
        return (Collection<Object>) ObjectOperations.newInstance(type);
    }

    private String resolveParentName(Field field, PropertyInfo fieldInfo, Class<?> parentType) {
        Object customParent = field.getParams().get("parentName");
        return customParent != null
                ? customParent.toString()
                : ObjectOperations.findParentPropertyName(parentType, fieldInfo.getGenericType());
    }

    /**
     * Applies a JSON object to an embedded value of the owner (`contact: {email: ...}`), keeping the properties it does
     * not bring. The descriptor can declare the whole value (`contact`) or only some of its properties
     * (`contact.email`); in the second case the others are ignored.
     *
     * @return false if the key is not an embedded value declared by the descriptor, so nothing was done
     * @throws ValidationError if one of the values cannot be converted
     */
    public static boolean applyEmbedded(ViewDescriptor descriptor, Object owner, String key, JsonNode node) {
        if (!node.isObject() || isTenantField(key)) {
            return false;
        }
        PropertyInfo info = ObjectOperations.getPropertyInfo(owner.getClass(), key);
        if (info == null || !isEmbeddable(info.getType()) || info.isAnnotationPresent(JsonIgnore.class)) {
            return false;
        }
        String prefix = key + ".";
        Set<String> declared = Viewers.getFields(descriptor).stream()
                .map(Field::getName)
                .filter(name -> name.startsWith(prefix))
                .map(name -> name.substring(prefix.length()))
                .collect(Collectors.toSet());
        if (declared.isEmpty() && descriptor.getField(key) == null) {
            return false;
        }
        applyProperties(owner, info, node, declared, "");
        return true;
    }

    private static boolean isEmbeddable(Class<?> type) {
        return Arrays.stream(type.getAnnotations()).anyMatch(a -> "Embeddable".equals(a.annotationType().getSimpleName()));
    }

    private static void applyProperties(Object owner, PropertyInfo info, JsonNode node, Set<String> declared, String path) {
        Object value = ObjectOperations.invokeGetMethod(owner, info);
        if (value == null) {
            value = ObjectOperations.newInstance(info.getType());
            ObjectOperations.invokeSetMethod(owner, info, value);
        }
        for (var entry : node.properties()) {
            PropertyInfo property = ObjectOperations.getPropertyInfo(info.getType(), entry.getKey());
            if (property == null || "class".equals(entry.getKey()) || isTenantField(property.getName())) {
                continue;
            }
            String name = path + entry.getKey();
            if (entry.getValue().isObject() && isEmbeddable(property.getType())) {
                applyProperties(value, property, entry.getValue(), declared, name + ".");
            } else if (declared.isEmpty() || declared.contains(name)) {
                Object propertyValue = getNodeValue(property, entry.getValue());
                try {
                    // by name: fluent setters are not seen as write methods by Java introspection
                    ObjectOperations.invokeSetMethod(value, entry.getKey(), propertyValue);
                } catch (ReflectionException e) {
                    LOGGER.warn("Cannot set " + name + ": " + e.getMessage());
                }
            }
        }
    }

    private void setSimpleField(Object object, Field field, PropertyInfo fieldInfo, JsonNode fieldNode) {
        String fieldName = field.getName();
        Object fieldValue = getNodeValue(fieldInfo, fieldNode, formatOf(field));
        try {
            ObjectOperations.invokeSetMethod(object, fieldName, fieldValue);
        } catch (ReflectionException e) {
            LOGGER.warn("Cannot parse json to field " + fieldName + " = " + fieldValue + ": " + e.getMessage());
        }
    }

    private ViewDescriptor resolveCollectionDescriptor(Class<?> genericType) {
        return DESCRIPTOR_CACHE.computeIfAbsent(genericType, type -> {
            ViewDescriptor descriptor = Viewers.findViewDescriptor(type, "json-form");
            return descriptor != null ? descriptor : Viewers.getViewDescriptor(type, "form");
        });
    }

    /**
     * Applies a collection field of a patch onto an existing entity. Only a many-to-many association of entities is
     * replaced, with the entities whose {@code id} the JSON array lists. Any other collection (owned children, element
     * collections) is left untouched: {@link #getNodeValue} cannot build it, and setting {@code null} would wipe the
     * current children.
     *
     * @param entity the entity being patched
     * @param info   the collection property
     * @param node   the JSON value of the property
     * @return whether the collection was written
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean applyCollectionPatch(Object entity, PropertyInfo info, JsonNode node) {
        if (!node.isArray() || !isManyToMany(info) || !DomainUtils.isEntity(info.getGenericType())) {
            return false;
        }
        Collection<Object> items = Set.class.isAssignableFrom(info.getType()) ? new LinkedHashSet<>() : new ArrayList<>();
        for (JsonNode item : node) {
            var id = item.get("id");
            if (id != null && !id.isNull()) {
                Object related = DomainUtils.lookupCrudService().find((Class) info.getGenericType(), id.asLong());
                if (related != null) {
                    items.add(related);
                }
            }
        }
        ObjectOperations.invokeSetMethod(entity, info, items);
        return true;
    }

    private static boolean isManyToMany(PropertyInfo info) {
        var annotations = new ArrayList<java.lang.annotation.Annotation>();
        if (info.getField() != null) {
            annotations.addAll(Arrays.asList(info.getField().getAnnotations()));
        }
        if (info.getReadMethod() != null) {
            annotations.addAll(Arrays.asList(info.getReadMethod().getAnnotations()));
        }
        return annotations.stream().anyMatch(a -> "ManyToMany".equals(a.annotationType().getSimpleName()));
    }

    /**
     * The account of an entity is set by the server, never by the client of the API.
     */
    public static boolean isTenantField(String name) {
        return "accountId".equals(name);
    }

    private static String formatOf(Field field) {
        Object format = field.getParams().get("format");
        return format != null ? format.toString() : null;
    }

    public static Object getNodeValue(PropertyInfo fieldInfo, JsonNode fieldNode) {
        return getNodeValue(fieldInfo, fieldNode, null);
    }

    /**
     * Converts a JSON value into the type of the property. A JSON null clears the property.
     *
     * @param format the date or time pattern of the field, when it is not written in ISO 8601
     * @throws ValidationError if the value cannot be converted, so a value is never silently replaced by null
     */
    public static Object getNodeValue(PropertyInfo fieldInfo, JsonNode fieldNode, String format) {
        Class<?> type = fieldInfo.getType();
        if (fieldNode.isNull()) {
            return null;
        }
        // A @Reference id is written to clients as {id, name}, so it is accepted back in that form too.
        if (fieldNode.isObject() && fieldInfo.isAnnotationPresent(Reference.class)) {
            JsonNode id = fieldNode.get("id");
            if (id == null || id.isNull()) {
                return null;
            }
            fieldNode = id;
        }
        try {
            if (DomainUtils.isEntity(type)) {
                JsonNode id = fieldNode.get("id");
                if (id == null || id.isNull()) {
                    return null;
                }
                Object reference = DomainUtils.lookupCrudService().find(type, id.asLong());
                if (reference == null) {
                    throw new ValidationError("Invalid reference for " + fieldInfo.getName());
                }
                return reference;
            }
            Function<JsonNode, Object> extractor = TYPE_EXTRACTORS.get(type);
            if (extractor != null) {
                return extractor.apply(fieldNode);
            }
            if (type.isEnum() || Temporal.class.isAssignableFrom(type) || Date.class.isAssignableFrom(type)) {
                String text = fieldNode.stringValue();
                return text == null || text.isBlank() ? null : parseText(type, text, format);
            }
        } catch (ValidationError e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ValidationError("Invalid value for " + fieldInfo.getName());
        }
        throw new ValidationError("Field " + fieldInfo.getName() + " cannot be written");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object parseText(Class<?> type, String text, String format) {
        if (type.isEnum()) {
            return Enum.valueOf((Class) type, text);
        }
        DateTimeFormatter formatter = format != null && !format.isBlank() && !List.of("date", "time", "basic", "full").contains(format)
                ? DateTimeUtils.getFormatter(format) : null;
        if (type == LocalDate.class) {
            return formatter != null ? LocalDate.parse(text, formatter) : LocalDate.parse(text);
        }
        if (type == LocalDateTime.class) {
            return formatter != null ? LocalDateTime.parse(text, formatter) : LocalDateTime.parse(text);
        }
        if (type == LocalTime.class) {
            return formatter != null ? LocalTime.parse(text, formatter) : LocalTime.parse(text);
        }
        if (type == Instant.class) {
            return Instant.parse(text);
        }
        if (type == OffsetDateTime.class) {
            return OffsetDateTime.parse(text);
        }
        if (type == ZonedDateTime.class) {
            return ZonedDateTime.parse(text);
        }
        if (type == Date.class) {
            return parseDate(text, formatter);
        }
        throw new ValidationError("Unsupported date type " + type.getSimpleName());
    }

    /**
     * Reads the formats the serializer writes: yyyy-MM-dd, yyyy-MM-ddTHH:mm:ss, HH:mm:ss, ISO with offset, or the field pattern.
     */
    private static Date parseDate(String text, DateTimeFormatter formatter) {
        ZoneId zone = ZoneId.systemDefault();
        if (formatter != null) {
            TemporalAccessor parsed = formatter.parseBest(text, ZonedDateTime::from, LocalDateTime::from, LocalDate::from);
            if (parsed instanceof ZonedDateTime zoned) {
                return Date.from(zoned.toInstant());
            }
            LocalDateTime dateTime = parsed instanceof LocalDateTime value ? value : ((LocalDate) parsed).atStartOfDay();
            return Date.from(dateTime.atZone(zone).toInstant());
        }
        if (text.length() == 10) {
            return Date.from(LocalDate.parse(text).atStartOfDay(zone).toInstant());
        }
        if (text.length() == 8 && text.charAt(2) == ':') {
            return Date.from(LocalTime.parse(text).atDate(LocalDate.EPOCH).atZone(zone).toInstant());
        }
        if (text.endsWith("Z") || text.lastIndexOf('+') > 10 || text.lastIndexOf('-') > 10) {
            return Date.from(new StdDateFormat().parse(text, new ParsePosition(0)).toInstant());
        }
        return Date.from(LocalDateTime.parse(text).atZone(zone).toInstant());
    }
}
