package net.hollowcube.command;


import org.junit.jupiter.api.Test;

class TestValidExecution extends BaseCommandTest {

    @Test
    void executesMatchedNode() {
        var root = mockExecutor();
        var a = mockExecutor();
        var ab = mockExecutor();
        var c = mockExecutor();
        manager.register("test", new CommandBuilder()
                .executes(root)
                .child("a", node -> node
                        .executes(a)
                        .child("b", b -> b.executes(ab)))
                .child("c", node -> node.executes(c))
                .node());

        manager.execute(sender, "test");
        assertExecuted(root);
        assertNotExecuted(a);

        manager.execute(sender, "test a");
        assertNotExecuted(root);
        assertExecuted(a);
        assertNotExecuted(c);

        manager.execute(sender, "test a b");
        assertNotExecuted(a);
        assertExecuted(ab);

        manager.execute(sender, "test c");
        assertNotExecuted(a);
        assertExecuted(c);
    }

}
