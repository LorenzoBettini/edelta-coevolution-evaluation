package edelta.benchmarks;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import edelta.lib.EdeltaModelManager;

class MigrationScenariosTest {
    private static final int SIZE = 17;

    @Test
    void generatorProducesValidGraphs() {
        for (int size : new int[] {3, SIZE, 1000}) {
            assertGraph(ModelGenerator.generate(size), size, false, 0);
        }
        assertThrows(IllegalArgumentException.class, () -> ModelGenerator.generate(2));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 4, 8, 16})
    void successivePhasesPreserveGraphAndAccumulateValues(int phases) {
        var input = ModelGenerator.generate(SIZE);
        var result = MigrationScenarios.successive(input, phases);
        assertGraph(result, SIZE, false, phases);
        assertGraph(input, SIZE, false, 0);
        assertIndependent(input, result);
        var again = MigrationScenarios.successive(input, phases);
        assertGraph(again, SIZE, false, phases);
        assertIndependent(result, again);
        assertGraph(input, SIZE, false, 0);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 4, 8})
    void allGroupingsProduceTheSameExpectedGraph(int phases) {
        var input = ModelGenerator.generate(SIZE);
        var result = MigrationScenarios.grouped(input, phases);
        assertGraph(result, SIZE, true, 1);
        assertGraph(input, SIZE, false, 0);
        assertIndependent(input, result);
        var combined = MigrationScenarios.grouped(input, 1);
        // Both independently checked against the exact same expected graph,
        // including order, identities of reference targets and all values.
        assertGraph(combined, SIZE, true, 1);
        assertTrue(EcoreUtil.equals(combined.getEPackage(ModelGenerator.PACKAGE),
                result.getEPackage(ModelGenerator.PACKAGE)));
        assertIndependent(combined, result);
        assertGraph(input, SIZE, false, 0);
    }

    @Test
    void rejectsInvalidPhaseCounts() {
        var input = ModelGenerator.generate(SIZE);
        assertThrows(IllegalArgumentException.class, () -> MigrationScenarios.successive(input, -1));
        for (int phases : new int[] {-1, 0, 3, 16}) {
            assertThrows(IllegalArgumentException.class, () -> MigrationScenarios.grouped(input, phases));
        }
    }

    private static void assertIndependent(EdeltaModelManager a, EdeltaModelManager b) {
        assertNotSame(a, b);
        assertNotSame(a.getEPackage(ModelGenerator.PACKAGE), b.getEPackage(ModelGenerator.PACKAGE));
        assertNotSame(ModelGenerator.personClass(a), ModelGenerator.personClass(b));
        assertNotSame(ModelGenerator.root(a), ModelGenerator.root(b));
        var left = ModelGenerator.objects(a);
        var right = ModelGenerator.objects(b);
        assertEquals(left.size(), right.size());
        for (int i = 0; i < left.size(); i++) {
            assertNotSame(left.get(i), right.get(i));
        }
    }

    private static void assertGraph(EdeltaModelManager manager, int size,
            boolean renamed, int increment) {
        assertEquals(1, manager.getEcoreResources().size());
        assertEquals(1, manager.getModelResources().size());
        var pkg = manager.getEPackage(ModelGenerator.PACKAGE);
        assertNotNull(pkg);
        assertEquals(ModelGenerator.NS_URI, pkg.getNsURI());
        assertEquals(2, pkg.getEClassifiers().size());
        var person = ModelGenerator.personClass(manager);
        var listClass = (EClass) pkg.getEClassifier("PersonList");
        var root = ModelGenerator.root(manager);
        assertSame(listClass, root.eClass());
        assertEquals(1, listClass.getEStructuralFeatures().size());
        var containment = (EReference) listClass.getEStructuralFeature("persons");
        assertTrue(containment.isContainment());
        assertSame(person, containment.getEReferenceType());
        assertEquals(-1, containment.getUpperBound());
        assertEquals(10, person.getEStructuralFeatures().size());
        var id = person.getEStructuralFeature("id");
        var friends = (EReference) person.getEStructuralFeature("friends");
        assertFalse(friends.isContainment());
        assertSame(person, friends.getEReferenceType());
        assertEquals(ModelGenerator.FRIENDS_PER_PERSON, friends.getLowerBound());
        var objects = ModelGenerator.objects(manager);
        assertEquals(size, objects.size());
        for (int j = 1; j <= ModelGenerator.ATTRIBUTES; j++) {
            String base = ModelGenerator.attributeName(j);
            var feature = person.getEStructuralFeature(base + (renamed ? "New" : ""));
            assertNotNull(feature);
            assertNull(person.getEStructuralFeature(base + (renamed ? "" : "New")));
            assertSame(EcorePackage.Literals.EINT, feature.getEType());
            assertEquals(1, feature.getLowerBound());
            for (int i = 0; i < size; i++) {
                var object = objects.get(i);
                assertTrue(object.eIsSet(feature));
                int expected = ModelGenerator.initialValue(i, j) + ((renamed || j == 1) ? increment : 0);
                assertEquals(expected, object.eGet(feature));
            }
        }
        for (int i = 0; i < size; i++) {
            EObject object = objects.get(i);
            assertSame(person, object.eClass());
            assertSame(root, object.eContainer());
            assertSame(root.eResource(), object.eResource());
            assertEquals(ModelGenerator.personId(i), object.eGet(id));
            var edges = (List<?>) object.eGet(friends);
            assertEquals(ModelGenerator.FRIENDS_PER_PERSON, edges.size());
            for (int j = 0; j < edges.size(); j++) {
                assertSame(objects.get(ModelGenerator.friendIndex(i, j + 1, size)), edges.get(j));
            }
        }
        assertValid(pkg);
        assertValid(root);
    }

    private static void assertValid(EObject object) {
        var diagnostic = Diagnostician.INSTANCE.validate(object);
        assertEquals(Diagnostic.OK, diagnostic.getSeverity(), diagnostic::toString);
    }
}
