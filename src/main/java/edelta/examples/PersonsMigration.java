package edelta.examples;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.XMLResource;

import edelta.lib.EdeltaModelManager;
import edelta.lib.EdeltaModelMigrator;

/** Standalone Java example of Ecore and model co-evolution. */
public final class PersonsMigration {
    private PersonsMigration() { }

    /** Evolve a loaded Persons metamodel and migrate its instances. */
    public static EdeltaModelManager migrate(EdeltaModelManager source) {
        var migrator = new EdeltaModelMigrator(source);
        var target = migrator.getEvolvingModelManager();
        var pkg = target.getEPackage("persons");
        var individual = (EClass) pkg.getEClassifier("Person");
        var firstName = (EAttribute) individual.getEStructuralFeature("firstname");
        var lastName = (EAttribute) individual.getEStructuralFeature("lastname");
        var age = (EAttribute) individual.getEStructuralFeature("age");

        // 1. Rename the class: no explicit migration rule is needed.
        individual.setName("Individual");

        // 2. Merge the name attributes, retaining the first feature's identity.
        EcoreUtil.remove(lastName);
        firstName.setName("fullName");
        migrator.transformAttributeValueRule(migrator.isRelatedTo(firstName),
            (feature, oldObj, oldValue) -> oldObj.eGet(feature) + " "
                + oldObj.eGet(oldObj.eClass().getEStructuralFeature("lastname")));

        // 3. Convert the string age to an integer, rejecting invalid ages.
        age.setEType(EcorePackage.Literals.EINT);
        migrator.transformAttributeValueRule(migrator.isRelatedTo(age),
            value -> parseAge((String) value));

        // 4. Specialize individuals according to the already converted age.
        individual.setAbstract(true);
        var adult = EcoreFactory.eINSTANCE.createEClass();
        adult.setName("Adult");
        adult.getESuperTypes().add(individual);
        pkg.getEClassifiers().add(adult);
        var minor = EcoreFactory.eINSTANCE.createEClass();
        minor.setName("Minor");
        minor.getESuperTypes().add(individual);
        pkg.getEClassifiers().add(minor);
        migrator.createInstanceRule(migrator.isRelatedTo(individual), oldObj -> {
            var oldAge = migrator.getOriginal(age);
            int years = (Integer) oldObj.eGet(oldAge);
            var chosen = years >= 18 ? adult : minor;
            return pkg.getEFactoryInstance().create(chosen);
        });

        migrator.copyModels();
        return target;
    }

    private static int parseAge(String value) {
        int age = Integer.parseInt(value);
        if (age < 0) {
            throw new IllegalArgumentException("Negative age: " + value);
        }
        return age;
    }

    /** Load real Ecore and XMI files into a fresh manager. */
    public static EdeltaModelManager load(Path directory) {
        var manager = new EdeltaModelManager();
        manager.loadEcoreFile(directory.resolve("Persons.ecore").toString());
        manager.loadModelFile(directory.resolve("Persons.xmi").toString());
        return manager;
    }

    public static void validate(EdeltaModelManager manager) {
        for (var resource : manager.getEcoreResources()) {
            if (!resource.getErrors().isEmpty()) {
                throw new IllegalArgumentException(resource.getErrors().toString());
            }
            resource.getContents().forEach(PersonsMigration::validate);
        }
        for (var resource : manager.getModelResources()) {
            if (!resource.getErrors().isEmpty()) {
                throw new IllegalArgumentException(resource.getErrors().toString());
            }
            resource.getContents().forEach(PersonsMigration::validate);
        }
    }

    private static void validate(EObject root) {
        var diagnostic = Diagnostician.INSTANCE.validate(root);
        if (diagnostic.getSeverity() != Diagnostic.OK) {
            throw new IllegalArgumentException(diagnostic.toString());
        }
    }

    /** Save the migrated resources in a different directory without overwriting files. */
    public static void run(Path input, Path output) throws IOException {
        var source = load(input);
        validate(source);
        var target = migrate(source);
        validate(target);

        Files.createDirectories(output);
        // Resolve real paths, including symlinks, before checking the destination.
        var destination = output.toRealPath();
        if (Files.isSameFile(input, destination)) {
            throw new IllegalArgumentException("Input and output directories must differ");
        }
        for (String name : new String[] {"Persons.ecore", "Persons.xmi"}) {
            if (Files.exists(destination.resolve(name), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Output already exists: " + destination.resolve(name));
            }
        }
        // Give the output resources their actual URIs before serializing.
        // Explicit schema locations make the XMI reloadable with its sibling Ecore.
        for (var resource : target.getEcoreResources()) {
            resource.setURI(URI.createFileURI(destination.resolve(resource.getURI().lastSegment()).toString()));
        }
        for (var resource : target.getModelResources()) {
            resource.setURI(URI.createFileURI(destination.resolve(resource.getURI().lastSegment()).toString()));
            ((XMLResource) resource).getDefaultSaveOptions().put(XMLResource.OPTION_SCHEMA_LOCATION, true);
        }
        target.saveEcores(destination.toString());
        target.saveModels(destination.toString());
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: PersonsMigration <input-directory> <output-directory>");
        }
        run(Path.of(args[0]), Path.of(args[1]));
        System.out.println("Migrated Persons.ecore and Persons.xmi to " + Path.of(args[1]).toAbsolutePath());
    }
}
