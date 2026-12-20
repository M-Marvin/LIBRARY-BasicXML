package de.m_marvin.basicxml.marshaling.adapter;

import de.m_marvin.basicxml.XmlException;
import de.m_marvin.basicxml.marshaling.internal.XmlClassField;

/**
 * An type adapter for converting between class field data type and XML data, there exist two versions of this interface, this one is only the super type of both
 * @param <V> The value type of the field
 * @param <P> The type of the parent class in which the fields data type class is defined, used when construction non-static classes
 */
public interface XmlClassFieldAdapter<V, P> {

	default public V adaptType(String str, P parentObject, XmlClassField<V, P> field) throws XmlException {
		return adaptType(str, parentObject);
	}

	default public V adaptType(String str, P parentObject) throws XmlException {
		throw new UnsupportedOperationException("unmarshaling not supported");
	}
	
	default public String typeString(V value, XmlClassField<V, ?> field) throws XmlException {
		return typeString(value);
	}
	
	default public String typeString(V value) throws XmlException {
		throw new UnsupportedOperationException("marshaling not supported");
	}
	
}
