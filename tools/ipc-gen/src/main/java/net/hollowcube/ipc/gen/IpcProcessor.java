package net.hollowcube.ipc.gen;

import com.google.auto.service.AutoService;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.TypeSpec;
import net.hollowcube.ipc.gen.wire.WireDescriptor.Use;
import org.jetbrains.annotations.Nullable;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.StandardLocation;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.*;

/// Generates everything the wire module needs from the types that define it.
///
/// For `@Ipc interface FooService`, in its own package:
/// - `FooClient implements FooService` — every method becomes `POST /foo/<method-name>` with the
///   arguments as named fields of a JSON object and the return value as the whole response body.
/// - `FooServer implements HttpHandler` — the same routing read backwards, over any implementation.
///
/// Then, for the wire as a whole — every method signature, every `@Payload` record, and every type
/// reachable from one:
/// - `net.hollowcube.ipc.WireAdapters`, the gson adapters `Wire.gson()` carries, one per enum
///   and sealed interface.
/// - `wire.json`, the descriptor `wireCheck` and `wireCompat` hold this build to.
/// - the native-image reachability metadata for every wire record, since gson reaches them
///   reflectively and a native image cannot see that.
///
/// Neither side names a route or a field as a string anyone writes: both are derived from the same
/// [ExecutableElement], so adding, renaming or retyping a method moves the client and the server
/// together or fails to compile. The wire descriptor is what catches the change that compiles fine
/// here but not against the client that is still running.
@AutoService(Processor.class)
public final class IpcProcessor extends AbstractProcessor {

    /// Where the descriptor lands in the class output, and so in the jar.
    static final String DESCRIPTOR_RESOURCE = "wire.json";
    /// Where native-image reads reachability metadata from a jar. Under `ipc/` so that a binary
    /// with hand-written metadata of its own keeps both files rather than one shadowing the other.
    static final String METADATA_RESOURCE = "META-INF/native-image/net.hollowcube/ipc/reachability-metadata.json";

    private boolean emitted;

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        var elements = processingEnv.getElementUtils();
        var services = annotated(roundEnv, elements.getTypeElement(IpcNames.IPC_ANNOTATION));
        var payloadRoots = annotated(roundEnv, elements.getTypeElement(IpcNames.PAYLOAD_ANNOTATION));
        if (services.isEmpty() && payloadRoots.isEmpty()) return false;

        var messager = processingEnv.getMessager();
        if (emitted) {
            // Every hand-written root is in the first round; one that appears later was generated,
            // and the descriptor already written does not know it.
            for (var element : services) messager.printError("ipc: wire roots cannot be generated", element);
            return false;
        }
        emitted = true;

        var walker = new WireWalker(messager);
        var models = new ArrayList<IpcModel>();
        for (var element : services) {
            var model = model((TypeElement) element);
            if (model == null) continue;
            models.add(model);

            write(model.clientName(), ClientEmitter.emit(messager, model));
            write(model.serverName(), ServerEmitter.emit(messager, model));
            for (var method : model.methods()) {
                var call = element.getSimpleName() + "." + method.name();
                for (var parameter : method.parameters()) {
                    walker.root(parameter, parameter.asType(), Use.REQUEST,
                        call + "(" + parameter.getSimpleName() + ")");
                }
                if (!method.isVoid() && !method.returnsBlob()) {
                    var path = call + "() returns";
                    if (method.returnedBlob() == null) walker.root(method.element(), method.returnType(), Use.RESPONSE, path);
                    else walker.rootWithBlob(method.element(), (DeclaredType) method.returnType(), path);
                }
            }
        }
        models.sort(Comparator.comparing(IpcModel::path));

        var payloads = payloads(walker, payloadRoots);
        if (!walker.ok() || payloads == null) return false;

        write(IpcNames.WIRE_ADAPTERS, AdaptersEmitter.factory(walker));
        writeResource(DESCRIPTOR_RESOURCE, DescriptorBuilder.build(models, walker, payloads).toJson());
        writeResource(METADATA_RESOURCE, MetadataEmitter.json(elements, walker));
        return false;
    }

    private static List<? extends Element> annotated(RoundEnvironment roundEnv, @Nullable TypeElement annotation) {
        if (annotation == null) return List.of();
        var out = new ArrayList<>(roundEnv.getElementsAnnotatedWith(annotation));
        out.sort(Comparator.comparing(element -> element.asType().toString()));
        return out;
    }

    /// Walks the `@Payload` records, answering key to record — or null having reported a problem.
    private @Nullable SortedMap<String, String> payloads(WireWalker walker, List<? extends Element> roots) {
        var messager = processingEnv.getMessager();
        var out = new TreeMap<String, String>();
        var ok = true;
        for (var root : roots) {
            var element = (TypeElement) root;
            var key = annotationValue(element, IpcNames.PAYLOAD_ANNOTATION, "value");
            var path = "@Payload(\"" + key + "\") " + element.getSimpleName();
            if (key.isBlank()) {
                messager.printError("ipc: a payload key cannot be blank", element);
                ok = false;
            }
            var previous = out.put(key, element.getQualifiedName().toString());
            if (previous != null) {
                messager.printError("ipc: payload key '" + key + "' is claimed by both " + previous + " and "
                    + element.getQualifiedName(), element);
                ok = false;
            }
            if (!walker.rootRecord(element, Use.MESSAGE, path)) ok = false;
        }
        return ok ? out : null;
    }

    private static String annotationValue(TypeElement element, String annotation, String member) {
        for (var mirror : element.getAnnotationMirrors()) {
            var type = (TypeElement) mirror.getAnnotationType().asElement();
            if (!type.getQualifiedName().contentEquals(annotation)) continue;
            for (var entry : mirror.getElementValues().entrySet()) {
                if (entry.getKey().getSimpleName().contentEquals(member)) return String.valueOf(entry.getValue().getValue());
            }
        }
        return "";
    }

    /// Validates one annotated element, reporting every problem it finds rather than the first, and
    /// answering null if it found any.
    private @Nullable IpcModel model(TypeElement element) {
        var messager = processingEnv.getMessager();
        if (element.getKind() != ElementKind.INTERFACE) {
            messager.printError("@Ipc must be an interface", element);
            return null;
        }
        if (!element.getTypeParameters().isEmpty()) {
            messager.printError("@Ipc interfaces cannot be generic; there is nothing to bind "
                + "the type argument to on the wire", element);
            return null;
        }

        var ok = true;
        var methods = new ArrayList<IpcModel.Method>();
        var seen = new HashSet<String>();
        for (var method : abstractMethods(element)) {
            var name = method.getSimpleName().toString();
            if (!method.getTypeParameters().isEmpty()) {
                messager.printError("ipc methods cannot be generic", method);
                ok = false;
            }
            if (!seen.add(name)) {
                // The method name is the route, so an overload is two methods at one address.
                messager.printError("ipc methods cannot be overloaded: '" + name + "' is declared twice", method);
                ok = false;
            }

            // A blob is the body, so it is taken out of the arguments the request object holds.
            var parameters = new ArrayList<VariableElement>();
            VariableElement blob = null;
            for (var parameter : method.getParameters()) {
                if (!isBlob(parameter.asType())) {
                    parameters.add(parameter);
                    continue;
                }
                if (blob != null) {
                    messager.printError("ipc methods take at most one blob: the request body is the blob", parameter);
                    ok = false;
                }
                if (Nullability.isNullable(parameter, parameter.asType())) {
                    messager.printError("a blob is the request body itself, so it cannot be null; "
                        + "a call that may have no body is two methods", parameter);
                    ok = false;
                }
                blob = parameter;
            }

            var returnsBlob = isBlob(method.getReturnType());
            if (returnsBlob && Nullability.isNullable(method, method.getReturnType())) {
                messager.printError("a blob is the response body itself, so it cannot be null; throw "
                    + "an IpcException(404) for one that is not there", method);
                ok = false;
            }

            RecordComponentElement returnedBlob = null;
            for (var component : components(method.getReturnType())) {
                if (!isBlob(component.asType())) continue;
                if (returnedBlob != null) {
                    messager.printError("a returned record holds at most one blob: the response body is the blob", component);
                    ok = false;
                }
                if (Nullability.isNullable(component, component.asType())) {
                    messager.printError("a blob is the response body itself, so it cannot be null; "
                        + "the record holding it can be", component);
                    ok = false;
                }
                returnedBlob = component;
            }

            methods.add(new IpcModel.Method(method, name, IpcNames.methodPath(name), List.copyOf(parameters), blob,
                method.getReturnType(), method.getReturnType().getKind() == TypeKind.VOID,
                returnsBlob, returnedBlob));
        }
        if (!ok) return null;

        var interfaceName = ClassName.get(element);
        var base = IpcNames.base(String.join("", interfaceName.simpleNames()));
        return new IpcModel(element, interfaceName,
            interfaceName.peerClass(base + IpcNames.CLIENT_SUFFIX),
            interfaceName.peerClass(base + IpcNames.SERVER_SUFFIX),
            IpcNames.servicePath(base), List.copyOf(methods));
    }

    private static List<? extends RecordComponentElement> components(TypeMirror type) {
        return type instanceof DeclaredType declared ? ((TypeElement) declared.asElement()).getRecordComponents() : List.of();
    }

    /// Whether a position holds the body itself rather than a value the wire encodes.
    static boolean isBlob(TypeMirror type) {
        return type.getKind() == TypeKind.DECLARED
            && ((TypeElement) ((DeclaredType) type).asElement()).getQualifiedName().contentEquals(IpcNames.BLOB_TYPE);
    }

    /// Every method the generated client has to implement — including inherited ones, since leaving
    /// one out would produce a class that does not compile rather than a diagnostic.
    private List<ExecutableElement> abstractMethods(TypeElement element) {
        var object = processingEnv.getElementUtils().getTypeElement("java.lang.Object");
        var methods = new ArrayList<ExecutableElement>();
        for (var method : ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(element))) {
            if (!method.getModifiers().contains(Modifier.ABSTRACT)) continue;
            if (method.getEnclosingElement().equals(object)) continue;
            methods.add(method);
        }
        return methods;
    }

    private void write(ClassName name, @Nullable TypeSpec type) {
        if (type == null) return; // The emitter reported its own diagnostic.
        try {
            JavaFile.builder(name.packageName(), type)
                .skipJavaLangImports(true)
                .indent("    ")
                .build()
                .writeTo(processingEnv.getFiler());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write " + name, e);
        }
    }

    private void writeResource(String path, String json) {
        try {
            var file = processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", path);
            try (Writer writer = file.openWriter()) {
                writer.write(json);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write " + path, e);
        }
    }

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(IpcNames.IPC_ANNOTATION, IpcNames.PAYLOAD_ANNOTATION);
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }
}
