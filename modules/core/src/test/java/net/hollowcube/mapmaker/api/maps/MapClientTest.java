package net.hollowcube.mapmaker.api.maps;

import com.sun.net.httpserver.HttpServer;
import io.opentelemetry.api.OpenTelemetry;
import net.hollowcube.ipc.map.*;
import net.hollowcube.ipc.util.IpcException;
import net.hollowcube.mapmaker.api.ApiClient;
import net.hollowcube.mapmaker.api.HttpClientWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MapClientTest {
    private final MapData map = MapData.draft(UUID.randomUUID(), UUID.randomUUID());
    private final Deque<IpcException> saveFailures = new ArrayDeque<>();
    private final AtomicInteger saves = new AtomicInteger();
    private HttpServer server;
    private MapClient client;

    @BeforeEach
    void start() throws Exception {
        var service = (MapService) Proxy.newProxyInstance(MapService.class.getClassLoader(),
            new Class<?>[]{MapService.class}, (_, method, args) -> {
                return switch (method.getName()) {
                    case "get" -> "missing".equals(args[0]) ? null : map;
                    case "upsertSaveState" -> {
                        saves.incrementAndGet();
                        var failure = saveFailures.poll();
                        if (failure != null) throw failure;
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                };
            });
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(MapServer.PATH, new MapServer(service));
        server.start();
        var url = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new MapClient.Http(new HttpClientWrapper(OpenTelemetry.noop(), url),
            new net.hollowcube.ipc.map.MapClient(HttpClient.newHttpClient(), url));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void updateSaveState_retriesAFailureButNotARefusal() {
        var update = SaveStateUpdate.builder(SaveStateType.PLAYING).playtime(1000).build();
        var id = UUID.randomUUID().toString();

        saveFailures.add(IpcException.unavailable("draining"));
        client.updateSaveState(map.id().toString(), map.owner().toString(), id, update);
        assertEquals(2, saves.getAndSet(0));

        saveFailures.add(IpcException.internal("lost the answer"));
        saveFailures.add(IpcException.conflict("save state is completed"));
        client.updateSaveState(map.id().toString(), map.owner().toString(), id, update);
        assertEquals(2, saves.getAndSet(0));

        saveFailures.add(IpcException.badRequest("unknown save state type"));
        assertThrows(IpcException.class,
            () -> client.updateSaveState(map.id().toString(), map.owner().toString(), id, update));
        assertEquals(1, saves.get());

        assertThrows(ApiClient.NotFoundError.class, () -> client.get("missing"));
    }
}
