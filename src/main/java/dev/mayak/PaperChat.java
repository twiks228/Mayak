package dev.mayak;

import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.Set;

final class PaperChat implements Listener {
    interface Handler {
        void receive(Player sender, String text, Cancellable event, Set<?> viewers);
    }
    // Resolve the Paper API at registration so the projects still compile with Spigot API.
    static void register(JavaPlugin plugin, EventPriority priority, Handler handler) {
        try {
            var type=Class.forName("io.papermc.paper.event.player.AsyncChatEvent").asSubclass(Event.class);
            var player=type.getMethod("getPlayer");
            var message=type.getMethod("message");
            var viewers=type.getMethod("viewers");
            var serializer=Class.forName("net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer");
            var plain=serializer.getMethod("plainText").invoke(null);
            var serialize=serializer.getMethod("serialize",Class.forName("net.kyori.adventure.text.Component"));
            plugin.getServer().getPluginManager().registerEvent(type,new PaperChat(),priority,(listener,event)->{
                try {
                    handler.receive((Player)player.invoke(event),(String)serialize.invoke(plain,message.invoke(event)),
                        (Cancellable)event,(Set<?>)viewers.invoke(event));
                } catch(Exception failure){
                    ((Cancellable)event).setCancelled(true);
                    throw new EventException(failure);
                }
            },plugin,true);
        } catch(ReflectiveOperationException ex){
            throw new IllegalStateException("Paper AsyncChatEvent and Adventure required",ex);
        }
    }
}
