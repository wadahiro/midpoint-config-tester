package com.github.wadahiro.midpoint.tester.internal;

import java.util.List;

import com.evolveum.midpoint.prism.PrismContext;
import com.evolveum.midpoint.prism.PrismObject;
import com.evolveum.midpoint.prism.PrismValue;
import com.evolveum.midpoint.prism.Visitable;
import com.evolveum.midpoint.schema.merger.resource.ResourceMergeOperation;
import com.evolveum.midpoint.util.exception.CommonException;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ResourceType;

/**
 * midPoint's own merge of a resource with its ancestors ({@code <super>}). Its {@code ResourceExpansionOperation}
 * cannot be used instead: it reads the ancestors from the repository and needs the real connectors' schemas, neither
 * of which there is before the import.
 */
final class ResourceMerge {

    private ResourceMerge() {
    }

    /**
     * @param chain the resource, then its ancestors, the nearest first; without {@code connectorConfiguration}, which
     *     midPoint merges by the connector's schema.
     * @return the resource with what it inherits.
     */
    static String merge(PrismContext prismContext, List<String> chain) {
        try {
            ResourceType merged = null;
            // as midPoint expands them: each ancestor with its own ancestors first
            for (int i = chain.size() - 1; i >= 0; i--) {
                PrismObject<ResourceType> resource =
                        prismContext.parserFor(chain.get(i)).xml().compat().parse();
                if (merged != null) {
                    new ResourceMergeOperation(resource.asObjectable(), merged).execute();
                }
                merged = resource.asObjectable();
            }
            // the merge records where each value comes from, which changes how it is written
            merged.asPrismObject().accept((Visitable visitable) -> {
                if (visitable instanceof PrismValue) {
                    ((PrismValue) visitable).getValueMetadata().clear();
                }
            });
            return prismContext.xmlSerializer().serialize(merged.asPrismObject());
        } catch (CommonException | RuntimeException e) {
            // midPoint throws unchecked ones too; either way it is this resource's problem, listed with the others
            throw new IllegalArgumentException("merging <super> failed: " + e.getMessage(), e);
        }
    }
}
