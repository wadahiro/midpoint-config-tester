package com.github.wadahiro.midpoint.tester.internal;

import static com.github.wadahiro.midpoint.tester.internal.Xml.child;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Resource definitions that inherit ({@code <super>}): the definitions of the deployment by OID, and the ancestors of
 * one of them, which the tester has to find itself as none is imported yet. Merging them is midPoint's
 * ({@code ResourceMerge}). What comes out is only for reading what the tester makes itself (the mirror, the typed
 * names), not what midPoint is given.
 */
final class ResourceInheritance {

    private final Map<String, Manifest.Target> targets;
    private final Map<String, Element> definitions = new LinkedHashMap<>();

    /** @param targets the manifest's targets by resource name, whose stored {@code schema} counts as declared. */
    ResourceInheritance(Map<String, Manifest.Target> targets) {
        this.targets = targets;
    }

    /** A {@code <resource>} of the deployment; a later one of the same OID replaces an earlier one. */
    void add(Element resource) {
        String oid = resource.getAttribute("oid");
        if (oid.isEmpty()) {
            return;
        }
        Element copy = standalone(resource);
        Element name = child(copy, "name");
        Manifest.Target target = name != null ? targets.get(name.getTextContent().trim()) : null;
        if (target != null && target.options.schema() != null) {
            try {
                MirrorResourceXml.useSchemaOf(target.options.schema(), copy);
            } catch (IllegalArgumentException e) {
                // reported when this resource itself is moved to its target
            }
        }
        definitions.put(oid, copy);
    }

    /**
     * The definition as written, then its ancestors, the nearest first, each a document of its own. An ancestor that
     * cannot be found ends the chain with a warning.
     */
    List<Element> chain(Element resource, List<String> warnings) {
        List<Element> chain = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        seen.add(resource.getAttribute("oid"));
        Element current = standalone(resource);
        while (true) {
            chain.add(current);
            Element parent = child(current, "super");
            if (parent == null) {
                return chain;
            }
            Element ref = child(parent, "resourceRef");
            String oid = ref != null ? ref.getAttribute("oid") : "";
            current = definitions.get(oid);
            if (current == null) {
                warnings.add("<super> refers to " + (oid.isEmpty() ? "no OID" : "resource " + oid + ", which is not in"
                        + " the config directories") + ": the tester does not see what it inherits");
                return chain;
            }
            if (!seen.add(oid)) {
                throw new IllegalArgumentException("<super> refers back to resource " + oid + " (" + seen + ")");
            }
        }
    }

    /**
     * The definition with what it inherits, as a document of its own.
     *
     * @param merger merges a chain of definitions without their connector configurations: what {@link #chain} gives,
     *     serialized, the additional connectors (which the mirror does not have) left out.
     */
    Element effective(Element resource, List<String> warnings, Function<List<String>, String> merger) {
        List<Element> chain = chain(resource, warnings);
        if (chain.size() == 1) {
            return chain.get(0);
        }
        List<String> definitionsOfChain = new ArrayList<>();
        for (Element definition : chain) {
            Element copy = standalone(definition);
            Element configuration = child(copy, "connectorConfiguration");
            if (configuration != null) {
                copy.removeChild(configuration);
            }
            Xml.children(copy, "additionalConnector").forEach(copy::removeChild);
            definitionsOfChain.add(Xml.serialize(copy.getOwnerDocument()));
        }
        Element effective = Xml.parse(merger.apply(definitionsOfChain)).getDocumentElement();
        addConfigurationProperties(effective, chain);
        return effective;
    }

    /**
     * The configuration properties of the chain, the nearest of each: the mirror reads some of them, and midPoint
     * merges them only with the schema of the real connector.
     */
    private static void addConfigurationProperties(Element effective, List<Element> chain) {
        Map<String, Element> properties = new LinkedHashMap<>();
        for (Element definition : chain) {
            Element configuration = child(definition, "connectorConfiguration");
            Element declared = configuration != null ? child(configuration, "configurationProperties") : null;
            if (declared != null) {
                for (Node n = Xml.firstElement(declared); n != null; n = Xml.nextElement(n)) {
                    properties.putIfAbsent(n.getLocalName(), (Element) n);
                }
            }
        }
        if (properties.isEmpty()) {
            return;
        }
        Document doc = effective.getOwnerDocument();
        Element configuration = doc.createElementNS(Xml.NS_C, "connectorConfiguration");
        Element merged = doc.createElementNS(Xml.NS_ICFC, "icfc:configurationProperties");
        properties.values().forEach(p -> merged.appendChild(copy(doc, p)));
        configuration.appendChild(merged);
        effective.appendChild(configuration);
    }

    /** The element as a document of its own, with the namespace declarations of its ancestors. */
    static Element standalone(Element element) {
        Document doc;
        try {
            doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
        Element copy = copy(doc, element);
        doc.appendChild(copy);
        return copy;
    }

    /** A copy for another document that keeps the prefixes its QName values may use. */
    private static Element copy(Document doc, Element element) {
        Element copy = (Element) doc.importNode(element, true);
        for (Node n = element.getParentNode(); n instanceof Element; n = n.getParentNode()) {
            NamedNodeMap attributes = n.getAttributes();
            for (int i = 0; i < attributes.getLength(); i++) {
                Attr attribute = (Attr) attributes.item(i);
                if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())
                        && !copy.hasAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, attribute.getLocalName())) {
                    copy.setAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, attribute.getName(), attribute.getValue());
                }
            }
        }
        return copy;
    }
}
