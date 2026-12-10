package edelta.benchmarks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import org.eclipse.emf.ecore.EAttribute;

import edelta.lib.EdeltaModelManager;
import edelta.lib.EdeltaModelMigrator;

/** The timed operations, deliberately independent of JMH. */
public final class MigrationScenarios {
    private MigrationScenarios() { }

    /** A: repeated increments on the same feature, including the final copy. */
    public static EdeltaModelManager successive(EdeltaModelManager source, int phases) {
        if (phases < 0) {
            throw new IllegalArgumentException("Negative phase count");
        }
        var migrator = new EdeltaModelMigrator(source);
        var target = migrator.getEvolvingModelManager();
        var attribute = ModelGenerator.valueAttribute(target, 1);
        for (int i = 0; i < phases; i++) {
            migrator.transformAttributeValueRule(migrator.isRelatedTo(attribute),
                    value -> ((Integer) value) + 1);
        }
        migrator.copyModels();
        return target;
    }

    /**
     * B: eight renames and eight increments per person, grouped into phases.
     * Each phase resolves the current source features by identity, not name.
     * A constant-time membership predicate avoids a linear search through the
     * group on every attribute visit.
     */
    public static EdeltaModelManager grouped(EdeltaModelManager source, int phases) {
        int count = ModelGenerator.ATTRIBUTES;
        if (phases <= 0 || count % phases != 0) {
            throw new IllegalArgumentException("Phases must divide " + count);
        }
        var migrator = new EdeltaModelMigrator(source);
        var target = migrator.getEvolvingModelManager();
        var attributes = new ArrayList<EAttribute>(count);
        for (int j = 1; j <= count; j++) {
            attributes.add(ModelGenerator.valueAttribute(target, j));
        }
        int groupSize = count / phases;
        for (int start = 0; start < count; start += groupSize) {
            Set<EAttribute> sourceAttributes = Collections.newSetFromMap(new IdentityHashMap<>());
            for (int j = start; j < start + groupSize; j++) {
                var attribute = attributes.get(j);
                attribute.setName(attribute.getName() + "New");
                // Recompute after each snapshot: source Ecore objects change.
                sourceAttributes.add(migrator.getOriginal(attribute));
            }
            migrator.transformAttributeValueRule(sourceAttributes::contains,
                    value -> ((Integer) value) + 1);
        }
        migrator.copyModels();
        return target;
    }
}
