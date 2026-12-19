package dev.friendnpcs.faith;

import dev.friendnpcs.FriendNPCsPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Small wrapper around Paper's dialog screen: a title, some text, and buttons that run code. */
final class Menus {

    record Button(Component label, Consumer<Player> onClick) {
        static Button of(String label, Consumer<Player> onClick) {
            return new Button(Component.text(label), onClick);
        }
    }

    private Menus() {}

    static void show(Player p, Component title, List<Component> body, List<Button> buttons, boolean escapable) {
        UUID pid = p.getUniqueId();
        List<ActionButton> actions = new ArrayList<>();
        for (Button b : buttons) {
            DialogAction action = b.onClick() == null ? null : DialogAction.customClick(
                    (view, audience) -> Bukkit.getScheduler().runTask(FriendNPCsPlugin.get(), () -> {
                        Player pl = Bukkit.getPlayer(pid);
                        if (pl != null && FriendNPCsPlugin.get().running()) b.onClick().accept(pl);
                    }),
                    ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build());
            actions.add(ActionButton.create(b.label(), null, 280, action));
        }
        if (actions.isEmpty()) actions.add(ActionButton.create(Component.text("OK"), null, 280, null));
        List<DialogBody> bodies = new ArrayList<>();
        for (Component c : body) bodies.add(DialogBody.plainMessage(c, 320));
        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title)
                        .canCloseWithEscape(escapable)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(actions).columns(1).build()));
        p.showDialog(dialog);
    }
}
