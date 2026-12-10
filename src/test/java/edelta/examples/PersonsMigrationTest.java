package edelta.examples;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcorePackage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import edelta.lib.EdeltaModelManager;

class PersonsMigrationTest {
    @TempDir
    Path temp;

    @Test
    void migratesLoadedModelsWithoutChangingSourceGraph() throws IOException {
        var input = copyInputs();
        var source = PersonsMigration.load(input);
        PersonsMigration.validate(source);
        var originalPerson = (EClass) source.getEPackage("persons").getEClassifier("Person");
        var originalObjects = people(source);
        var target = PersonsMigration.migrate(source);
        assertEvolved(target);
        assertOriginal(source);
        assertSame(originalPerson, source.getEPackage("persons").getEClassifier("Person"));
        assertNotSame(source.getEPackage("persons"), target.getEPackage("persons"));
        for (int i = 0; i < originalObjects.size(); i++) {
            assertNotSame(originalObjects.get(i), people(target).get(i));
        }
    }

    @Test
    void savesAndReloadsPortableResourcesAndLeavesInputFilesUnchanged() throws IOException {
        var input = copyInputs();
        var output = temp.resolve("output");
        byte[] beforeEcore = Files.readAllBytes(input.resolve("Persons.ecore"));
        byte[] beforeXmi = Files.readAllBytes(input.resolve("Persons.xmi"));

        PersonsMigration.main(new String[] {input.toString(), output.toString()});
        assertArrayEquals(beforeEcore, Files.readAllBytes(input.resolve("Persons.ecore")));
        assertArrayEquals(beforeXmi, Files.readAllBytes(input.resolve("Persons.xmi")));
        assertEvolved(PersonsMigration.load(output));

        // Copy both outputs to another directory; reload must not depend on
        // either the original Ecore or the output's former absolute location.
        var relocated = Files.createDirectory(temp.resolve("relocated"));
        for (String name : List.of("Persons.ecore", "Persons.xmi")) {
            Files.move(output.resolve(name), relocated.resolve(name));
            Files.delete(input.resolve(name));
        }
        assertEvolved(PersonsMigration.load(relocated));
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "-1", "2147483648"})
    void rejectsInvalidAgeWithoutSavingOutput(String value) throws IOException {
        var input = copyInputs();
        var model = input.resolve("Persons.xmi");
        Files.writeString(model, Files.readString(model).replace("age=\"36\"", "age=\"" + value + "\""));
        var output = temp.resolve("output");
        assertThrows(IllegalArgumentException.class, () -> PersonsMigration.run(input, output));
        assertFalse(Files.exists(output));
    }

    @Test
    void refusesToOverwriteInputsOrExistingOutputs() throws IOException {
        var input = copyInputs();
        byte[] originalEcore = Files.readAllBytes(input.resolve("Persons.ecore"));
        byte[] originalXmi = Files.readAllBytes(input.resolve("Persons.xmi"));
        assertThrows(IllegalArgumentException.class, () -> PersonsMigration.run(input, input));
        assertArrayEquals(originalEcore, Files.readAllBytes(input.resolve("Persons.ecore")));
        assertArrayEquals(originalXmi, Files.readAllBytes(input.resolve("Persons.xmi")));
        var output = Files.createDirectory(temp.resolve("output"));
        Files.writeString(output.resolve("Persons.xmi"), "existing output");
        assertThrows(IOException.class, () -> PersonsMigration.run(input, output));
        assertEquals("existing output", Files.readString(output.resolve("Persons.xmi")));
        assertFalse(Files.exists(output.resolve("Persons.ecore")));
    }

    private Path copyInputs() throws IOException {
        var input = Files.createDirectory(temp.resolve("input"));
        for (String name : List.of("Persons.ecore", "Persons.xmi")) {
            try (var stream = getClass().getResourceAsStream("/examples/persons/" + name)) {
                assertNotNull(stream);
                Files.copy(stream, input.resolve(name));
            }
        }
        return input;
    }

    private static void assertOriginal(EdeltaModelManager manager) {
        PersonsMigration.validate(manager);
        var pkg = manager.getEPackage("persons");
        assertEquals(2, pkg.getEClassifiers().size());
        var person = (EClass) pkg.getEClassifier("Person");
        assertFalse(person.isAbstract());
        assertNull(pkg.getEClassifier("Individual"));
        assertNull(person.getEStructuralFeature("fullName"));
        assertSame(EcorePackage.Literals.ESTRING, person.getEStructuralFeature("age").getEType());
        var objects = people(manager);
        assertEquals(3, objects.size());
        for (int i = 0; i < objects.size(); i++) {
            var object = objects.get(i);
            assertSame(person, object.eClass());
            assertEquals(List.of("Ada", "Ben", "Clara").get(i), value(object, "firstname"));
            assertEquals(List.of("Rossi", "Verdi", "Bianchi").get(i), value(object, "lastname"));
            assertEquals(List.of("36", "17", "18").get(i), value(object, "age"));
        }
        assertFriends(objects);
    }

    private static void assertEvolved(EdeltaModelManager manager) {
        PersonsMigration.validate(manager);
        var pkg = manager.getEPackage("persons");
        assertEquals(4, pkg.getEClassifiers().size());
        assertNull(pkg.getEClassifier("Person"));
        var individual = (EClass) pkg.getEClassifier("Individual");
        var adult = (EClass) pkg.getEClassifier("Adult");
        var minor = (EClass) pkg.getEClassifier("Minor");
        assertTrue(individual.isAbstract());
        assertFalse(adult.isAbstract());
        assertFalse(minor.isAbstract());
        assertEquals(List.of(individual), adult.getESuperTypes());
        assertEquals(List.of(individual), minor.getESuperTypes());
        assertNull(individual.getEStructuralFeature("firstname"));
        assertNull(individual.getEStructuralFeature("lastname"));
        assertSame(EcorePackage.Literals.ESTRING, individual.getEStructuralFeature("fullName").getEType());
        assertSame(EcorePackage.Literals.EINT, individual.getEStructuralFeature("age").getEType());
        assertSame(individual, ((EReference) individual.getEStructuralFeature("friend")).getEReferenceType());
        var root = manager.getModelResources().iterator().next().getContents().getFirst();
        assertSame(pkg.getEClassifier("PersonList"), root.eClass());
        var containment = (EReference) root.eClass().getEStructuralFeature("persons");
        assertTrue(containment.isContainment());
        assertSame(individual, containment.getEReferenceType());
        var objects = people(manager);
        assertEquals(3, objects.size());
        for (int i = 0; i < objects.size(); i++) {
            var object = objects.get(i);
            assertSame(List.of(adult, minor, adult).get(i), object.eClass());
            assertSame(root, object.eContainer());
            assertSame(root.eResource(), object.eResource());
            assertEquals(List.of("Ada Rossi", "Ben Verdi", "Clara Bianchi").get(i), value(object, "fullName"));
            assertEquals(List.of(36, 17, 18).get(i), value(object, "age"));
        }
        assertFriends(objects);
    }

    private static void assertFriends(List<EObject> objects) {
        assertSame(objects.get(1), value(objects.get(0), "friend"));
        assertSame(objects.get(0), value(objects.get(1), "friend"));
        assertSame(objects.get(0), value(objects.get(2), "friend"));
    }

    private static Object value(EObject object, String feature) {
        return object.eGet(object.eClass().getEStructuralFeature(feature));
    }

    @SuppressWarnings("unchecked")
    private static List<EObject> people(EdeltaModelManager manager) {
        var root = manager.getModelResources().iterator().next().getContents().getFirst();
        return (List<EObject>) value(root, "persons");
    }
}
