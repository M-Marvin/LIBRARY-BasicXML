package de.m_marvin.basicxml.marshaling.internal;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import de.m_marvin.basicxml.marshaling.XmlMarshalingException;
import de.m_marvin.basicxml.marshaling.adapter.XmlClassFieldAdapter;
import de.m_marvin.basicxml.marshaling.annotations.XmlEnum;
import de.m_marvin.basicxml.marshaling.annotations.XmlField;
import de.m_marvin.basicxml.marshaling.annotations.XmlType;
import de.m_marvin.basicxml.marshaling.annotations.XmlTypeAdapter;

/**
 * Describes information about an class field required for XML marshaling
 * @param <V> The value type of the field
 * @param <P> The type of the parent class in which the fields data type class is defined, used when construction non-static classes
 */
public record XmlClassField<V, P>(
		/** true if this fields data type is an XML primitive (java primitives + string and enums) **/
		boolean isPrimitive,
		/** type of this fields data container, can be a single value, a list or an map **/
		FieldType fieldType,
		/** java field that this class is describing */
		Field field,
		/** data type of the field **/
		Class<V> type,
		/** parent type for non static classes **/
		Class<P> parentType,
		/** optional type adapter used for converting to the fields data type **/
		XmlClassFieldAdapter<V, P> adapter
		) {
	
	public static enum FieldType {
		SINGLE_VALUE,
		VALUE_COLLECTION,
		REMAINING_MAP;
	}
	
	@SuppressWarnings("unchecked")
	public static <V, P> XmlClassField<V, P> makeFromField(Class<V> type, Field field) {
		Objects.requireNonNull(field, "field can not be null");
		
		field.trySetAccessible();
		
		if (!field.isAnnotationPresent(XmlField.class))
			throw new IllegalArgumentException("the supplied field is not annotated as an XML type object: " + field);
		
		XmlField xmlFieldAnnotation = field.getAnnotation(XmlField.class);
		XmlTypeAdapter xmlTypeAdapterAnnotation = field.getAnnotation(XmlTypeAdapter.class);
		
		FieldType fieldType = null;
		Class<V> dataType = null;
		switch (xmlFieldAnnotation.value()) {
		case ATTRIBUTE:
		case ELEMENT:
		case TEXT:
			fieldType = FieldType.SINGLE_VALUE;
			dataType = (Class<V>) field.getType();
			break;
		case ELEMENT_COLLECTION:
			fieldType = FieldType.VALUE_COLLECTION;
			dataType = (Class<V>) xmlFieldAnnotation.type();
			if (dataType == Void.class)
				throw new IllegalArgumentException("element collection field requires type parameter in annotation: " + field);
			if (!Collection.class.isAssignableFrom(field.getType()))
				throw new IllegalArgumentException("element collection field must be a subclass of collection: " + field);
			break;
		case REMAINING_ATTRIBUTE_MAP:
		case REMAINING_ELEMENT_MAP:
			fieldType = FieldType.REMAINING_MAP;
			dataType = (Class<V>) xmlFieldAnnotation.type();
			if (dataType == Void.class)
				throw new IllegalArgumentException("remaining element map field requires type parameter in annotation: " + field);
			if (!Map.class.isAssignableFrom(field.getType()))
				throw new IllegalArgumentException("remaining element map field must be a subclass of map: " + field);
			break;
		}
		
		boolean isPrimitive = dataType.isPrimitive() || 
				dataType == Boolean.class || 
				dataType == Byte.class ||
				dataType == Short.class ||
				dataType == Integer.class ||
				dataType == Long.class ||
				dataType == Float.class ||
				dataType == Double.class ||
				dataType == String.class || 
				dataType.isEnum();
		
		XmlClassFieldAdapter<V, P> adapter = null;
		Class<P> parentType = (Class<P>) type.getEnclosingClass();
		if (xmlTypeAdapterAnnotation != null) {
			Class<? extends XmlClassFieldAdapter<?, ?>> adapterClass = xmlTypeAdapterAnnotation.value();
			if (parentType == null || Modifier.isStatic(parentType.getModifiers()))
				parentType = (Class<P>) xmlTypeAdapterAnnotation.parent();
			if (parentType == Void.class)
				parentType = null;
			try {
				if (adapterClass.getEnclosingClass() != null && !Modifier.isStatic(adapterClass.getModifiers()))
					throw new IllegalArgumentException("the supplied type adapter class must be static: " + adapterClass);
				Constructor<? extends XmlClassFieldAdapter<?, ?>> constructor = adapterClass.getConstructor();
				adapter = (XmlClassFieldAdapter<V, P>) constructor.newInstance();
			} catch (NoSuchMethodException e) {
				throw new IllegalArgumentException("the supplied field's type adapter has no default constructor: " + field);
			} catch (InstantiationException | InvocationTargetException | IllegalArgumentException | IllegalAccessException e) {
				throw new LayerInstantiationException("failed to construct the type adapter instance for the supplied field: " + field, e);
			}
		}
		
		if (adapter == null) {
			XmlTypeAdapter fallbackAdapterAnnotation = dataType.getAnnotation(XmlTypeAdapter.class);
			if (fallbackAdapterAnnotation != null) {
				Class<? extends XmlClassFieldAdapter<?, ?>> adapterClass = fallbackAdapterAnnotation.value();
				try {
					if (adapterClass.getEnclosingClass() != null && !Modifier.isStatic(adapterClass.getModifiers()))
						throw new IllegalArgumentException("the supplied type adapter class must be static: " + adapterClass);
					Constructor<? extends XmlClassFieldAdapter<?, ?>> constructor = adapterClass.getConstructor();
					adapter = (XmlClassFieldAdapter<V, P>) constructor.newInstance();
				} catch (NoSuchMethodException e) {
					throw new IllegalArgumentException("the supplied field's fallback type adapter has no default constructor: " + field);
				}  catch (InstantiationException | IllegalAccessException | IllegalArgumentException | InvocationTargetException | SecurityException e) {
					throw new LayerInstantiationException("failed to construct the type fallback adapter instance for the supplied field type: " + dataType, e);
				}
			}
		}
		
		if (!dataType.isAnnotationPresent(XmlType.class) && adapter == null && !isPrimitive)
			throw new IllegalArgumentException("field type requires type adapter: " + field);
		
		return new XmlClassField<V, P>(isPrimitive, fieldType, field, dataType, parentType, adapter);
		
	}
	
	public void assign(Object xmlClassObject, V value, String key) throws XmlMarshalingException {
		try {
			switch (this.fieldType) {
			case SINGLE_VALUE:
				this.field.set(xmlClassObject, value);
				break;
			case VALUE_COLLECTION:
				@SuppressWarnings("unchecked")
				Collection<V> collection = (Collection<V>) this.field.get(xmlClassObject);
				if (collection == null) {
					try {
						@SuppressWarnings("unchecked")
						Constructor<Collection<V>> collectionConstructor = (Constructor<Collection<V>>) this.field.getType().getConstructor();
						collection = collectionConstructor.newInstance();
					} catch (NoSuchMethodException e) {
						throw new XmlMarshalingException("the collection class does not have an default constructor, and no instance is provided: " + this.field, e);
					} catch (InstantiationException | SecurityException | InvocationTargetException e) {
						throw new XmlMarshalingException("the collection class could not be constructed: " + this.field, e);
					}
					this.field.set(xmlClassObject, collection);
				}
				collection.add(value);
				break;
			case REMAINING_MAP:
				@SuppressWarnings("unchecked")
				Map<String, V> map = (Map<String, V>) this.field.get(xmlClassObject);
				if (map == null) {
					try {
						@SuppressWarnings("unchecked")
						Constructor<Map<String, V>> mapConstructor = (Constructor<Map<String, V>>) this.field.getType().getConstructor();
						map = mapConstructor.newInstance();
					} catch (NoSuchMethodException e) {
						throw new XmlMarshalingException("the map class does not have an default constructor, and now instance if provided: " + this.field, e);
					} catch (InstantiationException | SecurityException | InvocationTargetException e) {
						throw new XmlMarshalingException("the map class could not be constructed: " + this.field, e);
					}
					this.field.set(xmlClassObject, map);
				}
				map.put(key, value);
				break;
			}
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("the supplied type does not match the fields type", e);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("the field is not accessible", e);
		}
	}
	
	@SuppressWarnings("unchecked")
	public V[] query(Object xmlClassObject, String key) {
		try {
			switch (this.fieldType) {
			case SINGLE_VALUE:
				return (V[]) new Object[] { this.field.get(xmlClassObject) };
			case VALUE_COLLECTION:
				Collection<V> collection = (Collection<V>) this.field.get(xmlClassObject);
				if (collection == null) return (V[]) new Object[0];
				return (V[]) collection.toArray();
			case REMAINING_MAP:
				Map<String, V> map = (Map<String, V>) this.field.get(xmlClassObject);
				if (map == null) return (V[]) new Object[0];
				return (V[]) new Object[] { map.get(key) };
			default:
				throw new IllegalStateException();	
			}
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("the supplied type does not match the fields type", e);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("the field is not accessible", e);
		}
	}
	
	public Set<String> queryKeys(Object xmlClassObject) {
		try {
			if (this.fieldType != FieldType.REMAINING_MAP)
				throw new UnsupportedOperationException("field is not of type map");
			@SuppressWarnings("unchecked")
			Map<String, V> map = (Map<String, V>) this.field.get(xmlClassObject);
			return map.keySet();
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("the supplied type does not match the fields type", e);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("the field is not accessible", e);
		}
	}
	
	@SuppressWarnings({ "unchecked", "rawtypes" })
	public static <T> T adaptPrimitive(Class<T> primitive, String valueStr) {
		if (primitive == String.class) {
			return (T) valueStr;
		} else if (primitive == Boolean.class || primitive == boolean.class) {
			return (T) Boolean.valueOf(valueStr);
		} else if (primitive == Integer.class || primitive == int.class) {
			return (T) Integer.valueOf(valueStr);
		} else if (primitive == Short.class || primitive == short.class) {
			return (T) Short.valueOf(valueStr);
		} else if (primitive == Long.class || primitive == long.class) {
			return (T) Long.valueOf(valueStr);
		} else if (primitive == Double.class || primitive == double.class) {
			return (T) Double.valueOf(valueStr);
		} else if (primitive == Float.class || primitive == float.class) {
			return (T) Float.valueOf(valueStr);
		} else if (primitive.isEnum()) {
			if (valueStr == null) return null;
			for (T e : primitive.getEnumConstants()) {
				try {
					Field enumField = e.getClass().getDeclaredField(((Enum) e).name());
					XmlEnum enumAnnotation = enumField.getAnnotation(XmlEnum.class);
					if (enumAnnotation == null) {
						if (((Enum) e).name().equalsIgnoreCase(valueStr)) return e;
					} else if (enumAnnotation.value().equals(valueStr)) return e;
				} catch (NoSuchFieldError | NoSuchFieldException | SecurityException e1) {
					throw new RuntimeException("enum field access error", e1);
				}
			}
			return null;
		}
		throw new IllegalArgumentException("supplied class is not an XML primitive");
	}
	
	@SuppressWarnings("rawtypes")
	public static <T> String primitiveString(Class<T> primitive, T value) {
		if (primitive == String.class) {
			return (String) value;
		} else if (primitive == Boolean.class || primitive == boolean.class) {
			return Boolean.toString((Boolean) value);
		} else if (primitive == Integer.class || primitive == int.class) {
			return Integer.toString((Integer) value);
		} else if (primitive == Short.class || primitive == short.class) {
			return Short.toString((Short) value);
		} else if (primitive == Long.class || primitive == long.class) {
			return Long.toString((Long) value);
		} else if (primitive == Double.class || primitive == double.class) {
			return Double.toString((Double) value);
		} else if (primitive == Float.class || primitive == float.class) {
			return Float.toString((Float) value);
		} else if (primitive.isEnum()) {
			if (value == null) return null;
			try {
				Field enumField = value.getClass().getDeclaredField(((Enum) value).name());
				XmlEnum enumAnnotation = enumField.getAnnotation(XmlEnum.class) ;
				if (enumAnnotation == null) return ((Enum) value).name();
				return enumAnnotation.value();
			} catch (NoSuchFieldError | NoSuchFieldException | SecurityException e) {
				throw new RuntimeException("enum field access error", e);
			}
		}
		throw new IllegalArgumentException("supplied class is not an XML primitive");
	}
	
}
