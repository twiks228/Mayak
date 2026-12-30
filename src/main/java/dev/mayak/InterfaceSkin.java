package dev.mayak;
import java.util.*;
import org.bukkit.ChatColor;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
final class InterfaceSkin {
    static String title="§8◆ RiftCore • ",button="§b§l",text="§7";
    static int width=38;
    static String color(String s){return ChatColor.translateAlternateColorCodes('&',s);}
    static void load(JavaPlugin plugin)throws Exception{
        var file=new File(plugin.getDataFolder(),"interface.yml");if(!file.exists())plugin.saveResource(file.getName(),false);
        var config=new YamlConfiguration();config.load(file);
        title=color(config.getString("title","&8RiftCore • "));button=color(config.getString("button","&b&l"));text=color(config.getString("text","&7"));
        width=Math.clamp(config.getInt("line-length",38),20,80);
    }
    static List<String> wrap(List<String> rows){
        List<String> out=new ArrayList<>();
        for(String row:rows){
            String line=text;
            for(String part:row.trim().split(" +")){
                if(ChatColor.stripColor(line).length()>0&&ChatColor.stripColor(line+" "+part).length()>width){out.add(line);line=text+ChatColor.getLastColors(line);}
                line+=(ChatColor.stripColor(line).isEmpty()?"":" ")+part;
            }
            out.add(line);
        }
        return out;
    }
}
