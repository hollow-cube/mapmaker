package net.hollowcube.nativeimage;

import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import io.github.classgraph.ScanResult;
import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeClassInitialization;
import org.graalvm.nativeimage.hosted.RuntimeReflection;
import org.graalvm.nativeimage.hosted.RuntimeResourceAccess;
import org.jetbrains.annotations.NotNull;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;

/// Responsible for doing a bunch of dynamic registration required for native image.
///
/// * Record classes in net.hollowcube are automatically registered for reflection (required for gson)
///   This is a bit too broad most likely, should look into just using RuntimeGson.
/// * @RuntimeGson classes are automatically registered for reflection.
/// * Sealed PlayerState interfaces have their permitted subclasses registered, AbstractMapWorld looks them up.
/// * Canvas View implementations have their xml files registered as resources and actions/signals/etc are
///   registered for reflection
/// * Minestom MetadataDef subclasses are registered for runtime lookup.
public class HCNativeImageFeature implements Feature {

    @Override
    public void beforeAnalysis(BeforeAnalysisAccess access) {
        var canvasClasses = new CanvasClasses(access);

        try (ScanResult scanResult = new ClassGraph()
            .overrideClasspath(access.getApplicationClassPath())
            .enableClassInfo()
            .enableFieldInfo()
            .enableAnnotationInfo()
            .ignoreClassVisibility()
            .ignoreMethodVisibility()
            .ignoreFieldVisibility()
            .acceptPackages("net.hollowcube")
            .scan()) {

            scanResult.getSubclasses(Record.class)
                .forEach(ci -> processRecordClass(access, ci));

            scanResult.getClassesWithAnnotation("net.hollowcube.common.util.RuntimeGson")
                .forEach(ci -> processRuntimeGsonClass(access.findClassByName(ci.getName())));
            // Minestom types embedded in @RuntimeGson records (eg HubTransferData)
            processRuntimeGsonClass(access.findClassByName("net.minestom.server.coordinate.Pos"));
            processRuntimeGsonClass(access.findClassByName("net.minestom.server.coordinate.Vec"));

            scanResult.getClassesImplementing("net.hollowcube.mapmaker.map.PlayerState")
                .forEach(ci -> processPlayerState(access.findClassByName(ci.getName())));

            scanResult.getSubclasses("net.hollowcube.canvas.View")
                .forEach(classInfo -> processViewClass(access, canvasClasses, classInfo));

            processMinestomMetadataDef(access);
        }

        try (ScanResult scanResult = new ClassGraph()
            .overrideClasspath(access.getApplicationClassPath())
            .enableClassInfo()
            .ignoreClassVisibility()
            .acceptPackages("net.minestom", "net.kyori", "ch.qos.logback", "org.jctools", "it.unimi.dsi.fastutil", "com.google.gson", "io.nats.client")
            .scan()) {
            RuntimeClassInitialization.initializeAtBuildTime("net.hollowcube.mapmaker.isolate");
            for (var packageInfo : scanResult.getPackageInfo()) {
//                if ("net.minestom.server.network".equals(packageInfo.getName()))
//                    continue;
                if ("net.minestom.server.utils".equals(packageInfo.getName()))
                    continue;
                if ("net.minestom.server.network.packet".equals(packageInfo.getName()))
                    continue;
                System.out.println("PI: " + packageInfo.getName());
                RuntimeClassInitialization.initializeAtBuildTime(packageInfo.getName());
            }

            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.network.NetworkBufferImpl"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.network.NetworkBufferImpl$CompressionHolder"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.utils.PacketViewableUtils$ViewableStorage"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.utils.ObjectPool"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.network.player.PlayerSocketConnection"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.network.packet.PacketVanilla"));

            // LoginListener holds a static SecureRandom. GraalVM disallows Random/SecureRandom instances in the
            // image heap entirely, so it must not be initialized at build time by the blanket net.minestom init.
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("net.minestom.server.listener.preplay.LoginListener"));

            // https://github.com/nats-io/nats.java#integration-with-graalvm
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("java.security.SecureRandom"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("io.nats.client.support.RandomUtils"));
            RuntimeClassInitialization.initializeAtRunTime(access.findClassByName("io.nats.client.NUID"));
        }
    }

    private void processRecordClass(BeforeAnalysisAccess access, ClassInfo info) {
        if (info.getName().endsWith("Event")) return;
        var recordClass = access.findClassByName(info.getName());
        // The scan covers every net.hollowcube package on the classpath, not just the ones this
        // image is built out of, so a class it finds is not necessarily one the image has.
        if (recordClass == null) return;

        RuntimeReflection.register(recordClass);
        for (var ctor : recordClass.getDeclaredConstructors())
            RuntimeReflection.register(ctor);
        for (var comp : recordClass.getRecordComponents())
            RuntimeReflection.register(comp.getAccessor());
        RuntimeReflection.registerAllRecordComponents(recordClass);
    }

    private void processRuntimeGsonClass(Class<?> gsonClass) {
        if (gsonClass == null) return;

        RuntimeReflection.register(gsonClass);
        for (var ctor : gsonClass.getDeclaredConstructors())
            RuntimeReflection.register(ctor);
        for (var field : gsonClass.getDeclaredFields())
            RuntimeReflection.register(field);
        for (var field : gsonClass.getDeclaredMethods())
            RuntimeReflection.register(field);
        // gson enumerates with getDeclaredFields() and friends, which exact reachability metadata only
        // answers for classes registered for the bulk query, not just for each member.
        RuntimeReflection.registerAllDeclaredConstructors(gsonClass);
        RuntimeReflection.registerAllDeclaredFields(gsonClass);
        RuntimeReflection.registerAllDeclaredMethods(gsonClass);
        if (gsonClass.isRecord()) RuntimeReflection.registerAllRecordComponents(gsonClass);
    }

    private void processPlayerState(Class<?> stateClass) {
        if (stateClass == null || !stateClass.isSealed()) return;

        RuntimeReflection.register(stateClass);
        RuntimeReflection.registerAllPermittedSubclasses(stateClass);
    }

    private void processViewClass(@NotNull BeforeAnalysisAccess access, @NotNull CanvasClasses classes, @NotNull ClassInfo ci) {
        var unnamed = access.getApplicationClassLoader().getUnnamedModule();
        var viewClass = access.findClassByName(ci.getName());
        if (viewClass == null) return;

        // 1. Add the relevant xml file as an included resource
        var resourcePath = String.format("%s.xml", viewClass.getName().replace(".", "/"));
        RuntimeResourceAccess.addResource(unnamed, resourcePath);

        // 2. The class has to be accessible for Class.forName for imports
        RuntimeReflection.register(viewClass);

        // 3. The constructor which takes a Context has to be accessible for imports
        var contextConstructor = getContextConstructor(classes, viewClass);
        if (contextConstructor != null) RuntimeReflection.register(contextConstructor);

        // 4. All contextobject/outlet/outletgroup fields have to be writable
        RuntimeReflection.registerAllDeclaredFields(viewClass);
        RuntimeReflection.registerAllDeclaredMethods(viewClass);
        for (var field : viewClass.getDeclaredFields()) {
            boolean isRelevantField = field.getAnnotation(classes.outlet) != null
                                      || field.getAnnotation(classes.outletGroup) != null
                                      || field.getAnnotation(classes.contextObject) != null;
            if (isRelevantField) {
                RuntimeReflection.register(field);
            }
        }

        // 5. All action/signal methods have to be callable & discoverable
        for (var method : viewClass.getDeclaredMethods()) {
            boolean isRelevant = method.getAnnotation(classes.action) != null
                                 || method.getAnnotation(classes.signal) != null;
            if (isRelevant) {
                RuntimeReflection.register(method);
            }
        }
    }

    private Constructor<?> getContextConstructor(CanvasClasses classes, Class<?> viewClass) {
        try {
            return viewClass.getConstructor(classes.context);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private void processMinestomMetadataDef(BeforeAnalysisAccess access) {
        var metadataDefClass = access.findClassByName("net.minestom.server.entity.MetadataDef");
        RuntimeReflection.registerClassLookup(metadataDefClass.getName());

        // Also add all the subclasses.
        for (Class<?> subclass : metadataDefClass.getDeclaredClasses()) {
            RuntimeReflection.registerClassLookup(subclass.getName());
        }
    }

    private record CanvasClasses(
        @NotNull Class<?> context,
        @NotNull Class<? extends Annotation> contextObject,
        @NotNull Class<? extends Annotation> outlet,
        @NotNull Class<? extends Annotation> outletGroup,
        @NotNull Class<? extends Annotation> action,
        @NotNull Class<? extends Annotation> signal
    ) {
        @SuppressWarnings("unchecked")
        public CanvasClasses(BeforeAnalysisAccess access) {
            this(access.findClassByName("net.hollowcube.canvas.internal.Context"),
                (Class<? extends Annotation>) access.findClassByName("net.hollowcube.canvas.annotation.ContextObject"),
                (Class<? extends Annotation>) access.findClassByName("net.hollowcube.canvas.annotation.Outlet"),
                (Class<? extends Annotation>) access.findClassByName("net.hollowcube.canvas.annotation.OutletGroup"),
                (Class<? extends Annotation>) access.findClassByName("net.hollowcube.canvas.annotation.Action"),
                (Class<? extends Annotation>) access.findClassByName("net.hollowcube.canvas.annotation.Signal"));
        }
    }

}
