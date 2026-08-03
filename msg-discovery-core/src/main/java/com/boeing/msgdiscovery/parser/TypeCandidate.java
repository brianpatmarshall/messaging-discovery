package com.boeing.msgdiscovery.parser;

import com.boeing.msgdiscovery.model.MessagingSystem;

import java.util.Set;

/**
 * A type declared in the scanned project, described in just enough detail for the
 * wrapper detector to decide whether it is an in-house messaging abstraction.
 *
 * <p>Note this is only ever built for types <em>declared in the project being scanned</em>.
 * That is the whole trick behind wrapper detection: a type that holds a
 * {@code Connection} field and exposes {@code sendMessage(...)}, and which we compiled
 * from local source rather than found on the classpath, is by definition home-grown.
 *
 * @param simpleName        type name as written at call sites
 * @param fqn               fully qualified name; unique key for the wrapper node
 * @param filePath          declaring file
 * @param kind              CLASS, INTERFACE, ABSTRACT_CLASS or ENUM
 * @param isPublic          non-public types are rarely estate-wide abstractions
 * @param fieldTypes        simple names of every field's type
 * @param methodNames       names of public/protected methods, the wrapper's API surface
 * @param supertypes        simple names of extended/implemented types
 * @param systemsInside     messaging systems evidenced within this type's body
 * @param constructsVendorTypes true when the body does {@code new SomeVendorType(...)}
 * @param hasStaticApi      true when the messaging methods are static - the utility shape
 * @param lineNumber        declaration line
 */
public record TypeCandidate(
    String simpleName,
    String fqn,
    String filePath,
    Kind kind,
    boolean isPublic,
    Set<String> fieldTypes,
    Set<String> methodNames,
    Set<String> supertypes,
    Set<MessagingSystem> systemsInside,
    boolean constructsVendorTypes,
    boolean hasStaticApi,
    int lineNumber
) {

    public enum Kind {
        CLASS, ABSTRACT_CLASS, INTERFACE, ENUM
    }
}
