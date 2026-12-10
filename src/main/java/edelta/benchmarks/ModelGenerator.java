package edelta.benchmarks;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

import edelta.lib.EdeltaModelManager;

/** Deterministic, fully resolved dynamic EMF graphs; no file I/O. */
public final class ModelGenerator {
    public static final String PACKAGE = "persons";
    public static final String NS_URI = "https://example.org/edelta/benchmarks/persons";
    public static final int ATTRIBUTES = 8;
    public static final int FRIENDS_PER_PERSON = 2;

    private ModelGenerator() { }

    public static EdeltaModelManager generate(int size) {
        if (size <= FRIENDS_PER_PERSON) {
            throw new IllegalArgumentException("At least three persons are required");
        }
        var manager = new EdeltaModelManager();
        var factory = EcoreFactory.eINSTANCE;
        var ecore = EcorePackage.eINSTANCE;
        EPackage pkg = factory.createEPackage();
        pkg.setName(PACKAGE);
        pkg.setNsPrefix(PACKAGE);
        pkg.setNsURI(NS_URI);
        EClass list = factory.createEClass();
        list.setName("PersonList");
        EClass person = factory.createEClass();
        person.setName("Person");
        pkg.getEClassifiers().add(list);
        pkg.getEClassifiers().add(person);

        EAttribute id = factory.createEAttribute();
        id.setName("id");
        id.setEType(ecore.getEString());
        id.setLowerBound(1);
        id.setID(true);
        person.getEStructuralFeatures().add(id);
        var attributes = new ArrayList<EAttribute>(ATTRIBUTES);
        for (int j = 1; j <= ATTRIBUTES; j++) {
            EAttribute attribute = factory.createEAttribute();
            attribute.setName(attributeName(j));
            attribute.setEType(ecore.getEInt());
            attribute.setLowerBound(1);
            person.getEStructuralFeatures().add(attribute);
            attributes.add(attribute);
        }
        EReference persons = factory.createEReference();
        persons.setName("persons");
        persons.setEType(person);
        persons.setContainment(true);
        persons.setUpperBound(-1);
        list.getEStructuralFeatures().add(persons);
        EReference friends = factory.createEReference();
        friends.setName("friends");
        friends.setEType(person);
        friends.setLowerBound(FRIENDS_PER_PERSON);
        friends.setUpperBound(-1);
        person.getEStructuralFeatures().add(friends);

        // The public manager methods register the resources in the same way as
        // the migrator does. The prototypes only supply resource metadata.
        manager.createEcoreResource(prototype("Persons.ecore")).getContents().add(pkg);
        var modelResource = manager.createModelResource(prototype("Persons.xmi"));
        EObject root = pkg.getEFactoryInstance().create(list);
        modelResource.getContents().add(root);
        var objects = new ArrayList<EObject>(size);
        for (int i = 0; i < size; i++) {
            EObject object = pkg.getEFactoryInstance().create(person);
            object.eSet(id, personId(i));
            for (int j = 1; j <= ATTRIBUTES; j++) {
                object.eSet(attributes.get(j - 1), initialValue(i, j));
            }
            objects.add(object);
        }
        root.eSet(persons, objects);
        // Ring edges to the next two persons: distinct, no proxies, no random seed.
        for (int i = 0; i < size; i++) {
            var object = objects.get(i);
            object.eSet(friends, List.of(objects.get(friendIndex(i, 1, size)),
                    objects.get(friendIndex(i, 2, size))));
        }
        return manager;
    }

    private static XMIResourceImpl prototype(String name) {
        return new XMIResourceImpl(URI.createURI("memory:/" + name));
    }

    public static String personId(int index) {
        return "p" + index;
    }

    public static String attributeName(int index) {
        return "value" + index;
    }

    public static int initialValue(int personIndex, int attributeIndex) {
        // Non-default values (also outside the usual Integer cache).
        return 1000 + personIndex % 1000 + 100 * attributeIndex;
    }

    public static int friendIndex(int personIndex, int offset, int size) {
        return (int) (((long) personIndex + offset) % size);
    }

    public static EClass personClass(EdeltaModelManager manager) {
        return (EClass) manager.getEPackage(PACKAGE).getEClassifier("Person");
    }

    public static EAttribute valueAttribute(EdeltaModelManager manager, int index) {
        return (EAttribute) personClass(manager).getEStructuralFeature(attributeName(index));
    }

    public static EObject root(EdeltaModelManager manager) {
        return manager.getModelResources().iterator().next().getContents().getFirst();
    }

    @SuppressWarnings("unchecked")
    public static List<EObject> objects(EdeltaModelManager manager) {
        EObject root = root(manager);
        return (List<EObject>) root.eGet(root.eClass().getEStructuralFeature("persons"));
    }
}
