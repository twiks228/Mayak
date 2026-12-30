package dev.mayak;
import org.bukkit.OfflinePlayer;
final class Vars extends me.clip.placeholderapi.expansion.PlaceholderExpansion {
    private final Mayak plugin;
    Vars(Mayak p){plugin=p;}
    public String getIdentifier(){return "mayak";}
    public String getAuthor(){return "Mayak";}
    public String getVersion(){return plugin.getDescription().getVersion();}
    public boolean persist(){return true;}
    public String onRequest(OfflinePlayer p,String key){
        if(p==null)return "";
        return switch(key){
            case "coins","tokens","crystals" -> String.valueOf(plugin.total(p,key));
            case "network" -> String.valueOf(plugin.presence.size());
            default -> null;
        };
    }
}
