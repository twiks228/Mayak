package dev.mayak;

import java.io.*;
import java.sql.*;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.scheduler.BukkitTask;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public final class Mayak extends JavaPlugin implements Listener {
    final Hub hub=new Hub(this);
    final Community community=new Community(this);
    final Market market=new Market(this);
    Claims claims;
    final Reports reports=new Reports(this);
    final Clans clans=new Clans(this);
    final Map<UUID,Long> activity=new HashMap<>();
    void awake(Player p){
        activity.put(p.getUniqueId(),now());
        if(flag(p,"afk")){
            data.set(key(p)+"afk",false);save();
            say(p,tr(p,"§aС возвращением! AFK выключен.","§aWelcome back! AFK off."));
        }
    }
    void idleCheck(){
        int seconds=getConfig().getInt("afk-seconds",300);
        if(seconds<=0||!enabled("social"))return;
        for(var p:Bukkit.getOnlinePlayers()){
            long last=activity.computeIfAbsent(p.getUniqueId(),id->now());
            if(!flag(p,"afk")&&now()-last>=seconds*1000L){
                data.set(key(p)+"afk",true);save();say(p,tr(p,"§eВы в AFK. Двигайтесь, чтобы вернуться.","§eAFK. Move to return."));
            }
        }
    }
    @EventHandler public void interactAwake(org.bukkit.event.player.PlayerInteractEvent e){awake(e.getPlayer());}
    void gameMode(Player p,String cmd,String[] args){
        String mode=cmd.equals("gamemode")?(args.length==0?"":args[0].toLowerCase(Locale.ROOT)):cmd;
        GameMode value=switch(mode){
            case "0","s","gms","survival" -> GameMode.SURVIVAL;
            case "1","c","gmc","creative" -> GameMode.CREATIVE;
            case "2","a","gma","adventure" -> GameMode.ADVENTURE;
            case "3","sp","gmsp","spectator","specator","specrator" -> GameMode.SPECTATOR;
            default -> null;
        };
        int offset=cmd.equals("gamemode")?1:0;
        if(value==null||args.length>offset+1){
            p.sendMessage("§b/gamemode §f<режим> §7[ник]");
            p.sendMessage(" §30 §7• §fsurvival     §31 §7• §fcreative");
            p.sendMessage(" §32 §7• §fadventure    §33 §7• §fspectator");return;
        }
        Player q=args.length>offset?online(args[offset]):p;
        q.setGameMode(value);say(p,q.getName()+" §8→ §b"+q.getGameMode().name().toLowerCase(Locale.ROOT));
    }
    private List<String> guides(Player p){
        return cfg("guide").getKeys(false).stream().filter(n->{
            var command=Bukkit.getPluginCommand(n);
            if(command==null||!command.testPermissionSilent(p)||!allowed(p,n))return false;
            if(n.equals("donate")&&!donateEnabled())return false;
            if(command.getPlugin()==this&&!enabled(module(n)))return false;
            return admin(p)||p.hasPermission("mayak.unfiltered")||!getConfig().getBoolean("filter-commands",true)
                ||n.equals("ni")||getConfig().getStringList("visible-commands").contains(n);
        }).toList();
    }
    private void guideLink(Player p,String label,String command,boolean navigate,String hint){
        var row=new net.md_5.bungee.api.chat.TextComponent(label);
        var action=navigate?net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND:net.md_5.bungee.api.chat.ClickEvent.Action.SUGGEST_COMMAND;
        row.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(action,command));
        row.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
            new net.md_5.bungee.api.chat.hover.content.Text(hint)));
        p.spigot().sendMessage(row);
    }
    void helpPage(Player p,String[] args){
        var list=guides(p);
        String query=args.length==0?"":args[0].toLowerCase(Locale.ROOT).replaceFirst("^/","");
        int page=1;
        if(query.matches("[0-9]{1,6}"))page=Integer.parseInt(query);
        else if(!query.isBlank())list=list.contains(query)?List.of(query):list.stream().filter(n->n.startsWith(query)).toList();
        if(list.isEmpty()){say(p,tr(p,"Нет доступных команд по запросу","No matching commands"));return;}
        int pages=(list.size()+6)/7;
        page=Math.min(pages,Math.max(1,page));
        p.sendMessage("§3◆ §bMayak §8│ §f"+tr(p,"Подсказки","Commands")+" §7"+page+"/"+pages);
        p.sendMessage(tr(p,"§7Нажмите для ввода • /help home","§7Click to fill chat • /help home"));
        for(String n:list.subList((page-1)*7,Math.min(list.size(),page*7))){
            String usage=cfg("guide").getString(n+".syntax",n);
            String tip=cfg("guide").getString(n+(english(p)?".en":".ru"),n);
            guideLink(p," §b/"+usage+" §8› §f"+tip,"/"+n+" ",false,tip+"\n§b/"+usage);
        }
        if(page>1)guideLink(p,tr(p,"§a« Назад","§a« Previous"),"/help "+(page-1),true,"/help "+(page-1));
        if(page<pages)guideLink(p,tr(p,"§aДалее »","§aNext »"),"/help "+(page+1),true,"/help "+(page+1));
    }
    final YamlConfiguration data = new YamlConfiguration();
    private Connection db;
    private Class<?> economy;
    private Object provider;
    private YamlConfiguration gui;
    private final Map<UUID,Location> back = new HashMap<>();
    private final Map<UUID,BukkitTask> pending = new HashMap<>();
    private final Map<UUID, Request> requests = new HashMap<>();

    public void onEnable() {
        try{loadStyle();}catch(Exception e){throw new IllegalStateException(e);}
        saveDefaultConfig();
        if(!new File(getDataFolder(),"menus.yml").exists()) saveResource("menus.yml",false);
        gui = new YamlConfiguration();
        try {
            gui.load(new File(getDataFolder(),"menus.yml"));
            // Merge new settings without replacing an administrator's custom slots.
            getConfig().options().copyDefaults(true);
            if(!getConfig().getBoolean("rift-installed",false)){
                var visibleNew=new ArrayList<>(getConfig().getStringList("visible-commands"));visibleNew.remove("invitehome");
                for(String cmd:List.of("orders","sell","notifications","titles","donate"))if(!visibleNew.contains(cmd))visibleNew.add(cmd);
                getConfig().set("visible-commands",visibleNew);getConfig().set("rift-installed",true);
            }
            if(!getConfig().getBoolean("community-installed",false)){
                var add=new ArrayList<>(getConfig().getStringList("visible-commands"));
                for(String cmd:List.of("settings","profile","top","events","ah","shop"))if(!add.contains(cmd))add.add(cmd);
                getConfig().set("visible-commands",add);getConfig().set("community-installed",true);
            }
            var visible=new ArrayList<>(getConfig().getStringList("visible-commands"));
            if(!getConfig().getBoolean("added-social-commands",false)){
                for(String cmd:List.of("clan","help","afk"))if(!visible.contains(cmd))visible.add(cmd);
                getConfig().set("visible-commands",visible);getConfig().set("added-social-commands",true);
            }
            saveConfig();
            var defaults=YamlConfiguration.loadConfiguration(new InputStreamReader(getResource("menus.yml"),java.nio.charset.StandardCharsets.UTF_8));
            var buttons=gui.getConfigurationSection("buttons");
            var occupied=new HashSet<Integer>();
            for(String b:buttons.getKeys(false))occupied.add(buttons.getInt(b+".slot"));
            for(String b:defaults.getConfigurationSection("buttons").getKeys(false)){
                String path="buttons."+b;
                if(gui.contains(path)||occupied.contains(defaults.getInt(path+".slot")))continue;
                gui.createSection(path,defaults.getConfigurationSection(path).getValues(false));
            }
            gui.save(new File(getDataFolder(),"menus.yml"));
            boolean mysql = getConfig().getString("storage","sqlite").equalsIgnoreCase("mysql");
            Class.forName(mysql?"com.mysql.cj.jdbc.Driver":"org.sqlite.JDBC");
            db = mysql ? DriverManager.getConnection(getConfig().getString("mysql.url"),
                getConfig().getString("mysql.user"),getConfig().getString("mysql.password"))
                : DriverManager.getConnection("jdbc:sqlite:"+new File(getDataFolder(),"mayak.db").getAbsolutePath());
            try(Statement st=db.createStatement()){
                st.executeUpdate("CREATE TABLE IF NOT EXISTS mayak_state (id INTEGER PRIMARY KEY, payload LONGTEXT NOT NULL)");
                try(ResultSet rs=st.executeQuery("SELECT payload FROM mayak_state WHERE id=1")){
                    if(rs.next()) data.loadFromString(rs.getString(1));
                    else {
                        File old = new File(getDataFolder().getParentFile(),"HomePort/data.yml");
                        if(old.isFile()) data.load(old);
                    }
                }
            }
            save();
            if(getConfig().getBoolean("use-vault")){
                economy=Class.forName("net.milkbowl.vault.economy.Economy");
                var registration=Bukkit.getServicesManager().getRegistration(economy);
                if(registration==null) throw new IllegalStateException("Нет провайдера Vault Economy");
                provider=registration.getProvider();
            }
        } catch(Exception e){ throw new IllegalStateException("Ошибка запуска Mayak",e); }
        getServer().getPluginManager().registerEvents(this,this); Labels.load(this); PaperChat.register(this,EventPriority.HIGH,this::chat);
        Bukkit.getWorlds().forEach(this::quiet);
        init();
        int period=gui.getInt("animation-ticks",6);
        if(period>0) Bukkit.getScheduler().runTaskTimer(this,this::animate,period,period);
    }


    private final java.util.concurrent.ExecutorService writer=java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile String failure;
    private boolean dirty;
    void save(){dirty=true;}
    private void backup(){
        String yaml=data.saveToString();
        var folder=getDataFolder().toPath().resolve("backups");
        int slot=Math.floorMod(backupIndex++,12);
        writer.execute(()->{
            try{
                java.nio.file.Files.createDirectories(folder);
                var tmp=folder.resolve("state.tmp");
                java.nio.file.Files.writeString(tmp,yaml);
                java.nio.file.Files.move(tmp,folder.resolve("state-"+slot+".yml"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                var regions=folder.getParent().resolve("claims.yml");
                if(java.nio.file.Files.isRegularFile(regions))java.nio.file.Files.copy(regions,folder.resolve("claims-"+slot+".yml"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }catch(IOException e){getLogger().log(java.util.logging.Level.SEVERE,"Backup",e);}
        });
    }
    int backupIndex=(int)(System.currentTimeMillis()/3600000);
    private void flush(){
        if(!dirty||db==null)return;
        String snapshot=data.saveToString();
        dirty=false;
        writer.submit(()->{
            try(var ps=db.prepareStatement("REPLACE INTO mayak_state (id,payload) VALUES (1,?)")){
                ps.setString(1,snapshot); ps.executeUpdate(); failure=null;
            }catch(SQLException e){failure=e.toString();getLogger().severe(failure);}
        });
    }
    private void init(){
        Bukkit.getScheduler().runTaskTimer(this,()->claims.cleanup(),1200,72000);
        hub.discord("status","Mayak 0.9.1 запущен");
        Bukkit.getPluginManager().registerEvents(community,this);
        Bukkit.getPluginManager().registerEvents(market,this);
        Bukkit.getScheduler().runTaskTimer(this,community::tick,200,100);
        Bukkit.getScheduler().runTaskTimer(this,this::idleCheck,100,100);
        if(provider==null && getConfig().getBoolean("vault-provider",true) && installed("Vault"))Bridge.install(this);
        if(installed("PlaceholderAPI"))new Vars(this).register();
        getServer().getMessenger().registerOutgoingPluginChannel(this,"BungeeCord");
        long period=getConfig().getLong("backup-minutes",60);
        if(period>=5&&period<=10080)Bukkit.getScheduler().runTaskTimer(this,this::backup,1200,period*1200L);
        Bukkit.getScheduler().runTaskTimer(this,()->{if(failure!=null)dirty=true;flush();},20,20);
        Bukkit.getScheduler().runTaskTimer(this,this::minute,1200,1200);
        Bukkit.getScheduler().runTaskTimer(this,this::announce,20,20);
        Bukkit.getOnlinePlayers().forEach(this::remember);
        checkUpdates();
        try{claims=new Claims(this);}catch(Exception e){throw new IllegalStateException("Cannot load protection",e);}
        int refresh=Math.max(10,cfg("display").getInt("refresh-ticks",40));
        Bukkit.getScheduler().runTaskTimer(this,this::refreshAll,10,refresh);
    }
    boolean installed(String name){return Bukkit.getPluginManager().isPluginEnabled(name);}
    long now(){return System.currentTimeMillis();}
    long day(){return now()/86400000;}
    String key(Player p){return "user."+p.getUniqueId()+".";}
    boolean flag(Player p,String k){return data.getBoolean(key(p)+k);}
    boolean toggle(Player p,String k){boolean v=!flag(p,k);data.set(key(p)+k,v);save();say(p,k+" "+(v?"ON":"OFF"));return v;}
    boolean admin(CommandSender p){return p.hasPermission("mayak.admin");}
    boolean enabled(String k){return getConfig().getBoolean("modules."+k,true);}
    String tr(Player p,String ru,String en){return english(p)?en:ru;}
    void say(CommandSender s,String msg){s.sendMessage("§3◆ §bMayak §8› §f"+(s instanceof Player user?local(user,msg):msg));}
    void rich(Player p,String text){
        ((net.kyori.adventure.audience.Audience)(Object)p).sendMessage(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(text));
    }
    String arg(String[] a,int i){if(i>=a.length)throw new IllegalArgumentException("Проверьте аргументы / Check arguments");return a[i];}
    String rest(String[] a,int i){arg(a,i);return String.join(" ",Arrays.copyOfRange(a,i,a.length));}
    Player online(String name){var p=Bukkit.getPlayerExact(name);if(p==null)throw new IllegalArgumentException("Offline");return p;}
    String slug(String s){if(!s.matches("[a-zA-Zа-яА-ЯёЁ0-9_-]{1,24}"))throw new IllegalArgumentException("Invalid name");return s;}
    void append(String path,String s){var l=data.getStringList(path);l.add(s);data.set(path,l);save();}
    void audit(CommandSender s,String action){
        String line=java.time.Instant.now()+" "+s.getName()+" "+action;
        getLogger().info(line);
        append("audit",line);
    }
    int quota(Player p,String feature,int fallback){
        var plugin=Bukkit.getPluginManager().getPlugin("J2KPerms");
        if(plugin!=null&&plugin.isEnabled())try{
            int n=(int)plugin.getClass().getMethod("configuredLimit",Player.class,String.class).invoke(plugin,p,feature);
            if(n>=1&&n<=9999)return n;
        }catch(ReflectiveOperationException ignored){}
        return fallback;
    }
    int limit(Player p){
        int n=getConfig().getInt("max-homes",5);
        for(var perm:p.getEffectivePermissions())if(perm.getValue()&&perm.getPermission().matches("mayak[.]homes[.][0-9]{1,6}"))
            n=Math.max(n,Integer.parseInt(perm.getPermission().substring(12)));
        return quota(p,"homes",n);
    }
    final Map<String,Long> clocks=new HashMap<>();
    private String module(String c){
        return switch(c){
            case "tpa","tpaccept","tpdeny","tpahere","tptoggle","tpauto","tpcancel","home","homes","sethome","delhome","warp","warps","setwarp","delwarp","spawn","back","rtp","visit" -> "travel";
            case "pay","paytoggle","payconfirm","balance","bal","baltop","transactions","bank","graph" -> "economy";
            case "kit","kits","daily","promo" -> "rewards";
            case "clan","msg","r","ignore","mail","realname","friends","party","discord","site","rules","afk" -> "social";
            case "ptime","pweather","ext","suicide" -> "utilities";
            case "menu","theme","lang" -> "interface";
            case "setspawn","tphere","eco","menuedit","broadcast","socialspy","day","night","sun","rain","admin","vanish","invsee","ecsee","freeze","kick","ban","tempban","unban","mute","tempmute","unmute","warn","reports","history","clearchat","clearlag","staffchat","maintenance","gamemode","gmc","gms","gmsp","gma","clear","sudo","mayak" -> "admin";
            case "ah","shop","sell","orders" -> "market";
            case "mod" -> "admin";
            case "report","servergo" -> "general";
            default -> "general";
        };
    }
    public boolean onCommand(CommandSender s,Command command,String label,String[] a){
        String c=command.getName();
        try{
            if(a.length==0&&Set.of("ban","kick","warn","tempban","tempmute","history","mute","unban","unmute","invsee","ecsee","freeze","tphere","servergo","tpa","pay","report","msg","broadcast","eco","ignore","sudo","promo","visit","mregion").contains(c)){
                say(s,usage(s,c));return true;
            }
            if(!enabled(module(c))||Set.of("orders","sell","ah","shop").contains(c)&&!enabled("economy")){say(s,"Module disabled");return true;}
            if(module(c).equals("admin"))audit(s,c+" "+String.join(" ",a));
            if(c.equals("gui")){
                if(a.length>0&&a[0].equalsIgnoreCase("edit")&&s instanceof Player viewer&&admin(viewer)){layout(viewer,null);return true;}
                if(s instanceof Player user)open(user,"menu",0);return true;
            }
            if(c.equals("mayak")){
                if(s instanceof Player viewer && (a.length==0||a[0].equalsIgnoreCase("admin"))){adminPanel(viewer);return true;}
                if(a.length>0&&Set.of("edit","draft","preview","publish","discard").contains(a[0])&&s instanceof Player editor){
                    if(!available(editor))return true;
                    switch(a[0]){
                        case "draft" -> startDraft(editor);
                        case "preview" -> previewDraft(editor);
                        case "publish","discard" -> confirmDraft(editor,a[0].equals("publish"));
                        default -> layout(editor,null);
                    }return true;
                }
                if(a.length>0&&Set.of("undo","redo").contains(a[0])&&s instanceof Player editor){restoreLayout(editor,a[0].equals("undo"));return true;}
                if(a.length>0&&a[0].equals("help")){say(s,"/mayak admin | edit | draft | preview | publish | discard | undo | redo | reload | debug | version • /region • /setwarp <name>");return true;}
                if(a.length>0&&a[0].equals("reload")){
                    undo.clear();redo.clear();layoutRevision++;reloadConfig();loadStyle();claims.reload();gui.load(new File(getDataFolder(),"menus.yml"));refreshAll();say(s,"Reload OK");
                }else say(s,"0.9.1 • SQL "+(failure==null?"OK":failure)+" • Vault "+(provider!=null?"external":installed("Vault"))+" • PAPI "+installed("PlaceholderAPI")+" • J2K "+installed("J2KPerms"));
                return true;
            }
            if(c.equals("maintenance") && !(s instanceof Player)){
                data.set("maintenance",!data.getBoolean("maintenance"));save();say(s,"Maintenance "+data.getBoolean("maintenance"));return true;
            }
            if(c.equals("eco")){eco(s,a);return true;}
            if(c.equals("broadcast")){for(var q:Bukkit.getOnlinePlayers())rich(q,rest(a,0));return true;}
            if(!(s instanceof Player p)){say(s,"Players only");return true;}
            if(Set.of("ah","shop","clan").contains(c)&&!p.hasPermission("mayak.feature."+c)){say(p,tr(p,"Нет доступа","No permission"));return true;}
            if(c.equals("staffchat")){staffMessage(p,String.join(" ",a));return true;}
            if(c.equals("region")){
                if(claims==null||!enabled("claims"))throw new IllegalArgumentException("Module disabled");
                claims.command(p,c,a);return true;
            }
            if(c.equals("channel")){
                String mode=arg(a,0).toLowerCase(Locale.ROOT);
                if(!Set.of("local","global","staff").contains(mode)||mode.equals("staff")&&!admin(p))throw new IllegalArgumentException("/channel local | global");
                staffMode.remove(p.getUniqueId());
                if(mode.equals("staff"))staffMode.add(p.getUniqueId());
                else {data.set(key(p)+"global",mode.equals("global"));save();}
                say(p,"✓ "+mode);return true;
            }
            String k=key(p)+c;
            if(clocks.getOrDefault(k,0L)>now()){say(p,word(p,"wait")+" "+duration(p,clocks.get(k)-now()+999));return true;}
            long price=Set.of("setwarp","delwarp").contains(c)?0:getConfig().getLong("prices."+c);
            if(price>0)adjust(p,"coins",-price,c);
            switch(c){
                case "menu" -> {
                    if(a.length>0 && a[0].equalsIgnoreCase("edit")){
                        if(!admin(p))throw new IllegalArgumentException("No permission");
                        layout(p,null);
                    }else open(p,"menu",0);
                }
                case "homes","warps" -> open(p,c,0);
                case "profile" -> community.profile(p,a.length==0?p.getUniqueId():known(a[0]));
                case "top" -> community.top(p,0,0);
                case "settings" -> community.settings(p);
                case "events" -> community.events(p);
                case "mod" -> {if(admin(p))community.staff(p,0);}
                case "orders" -> market.orders(p,0);
                case "sell" -> market.sell(p);
                case "notifications" -> hub.inbox(p,0);
                case "ah" -> market.browse(p,"auction.",0,0);
                case "shop" -> market.directory(p,0);
                case "sidebar" -> toggleBoard(p);
                case "regioninfo" -> say(p,format(p,"&b{region} &8• &7{ownerLabel} &f{owner}",zone(p)));
                case "mregion" -> region(p,a);
                case "guiedit" -> layout(p,null);
                case "spawn","setspawn","back","rtp" -> extra(p,c,a);
                case "home","sethome","delhome","setwarp","delwarp","warp" -> {
                    if(c.equals("home")&&a.length==0){
                        var options=names(p,true);
                        if(options.isEmpty()){say(p,word(p,"first"));open(p,"homes",0);}
                        else if(options.size()==1)point(p,c,new String[]{options.getFirst()});
                        else open(p,"homes",0);
                    }else if(c.equals("warp")&&a.length==0)open(p,"warps",0);else point(p,c,a);
                }
                case "report" -> reports.file(p,a);
                case "clan" -> clans.run(p,a);
                case "help" -> helpPage(p,a);
                case "servergo" -> connect(p,presence.getOrDefault(arg(a,0),a[0]));

                default -> {
                    switch(module(c)){
                        case "travel" -> request(p,c,a);
                        case "economy" -> money(p,c,a);
                        case "rewards" -> rewards(p,c,a);
                        case "interface" -> style(p,c,a);
                        case "social" -> social(p,c,a);
                        default -> staff(p,c,a);
                    }
                }
            }
            clocks.put(k,now()+1000L*getConfig().getInt("cooldowns."+c));
        }catch(IllegalArgumentException|ArithmeticException e){say(s,e.getMessage()!=null&&e.getMessage().contains("Check arguments")?usage(s,c):String.valueOf(e.getMessage()));}
        catch(Exception e){getLogger().warning(e.toString());say(s,"Ошибка / Error");}
        return true;
    }
    @EventHandler(ignoreCancelled=true) public void aliases(org.bukkit.event.player.PlayerCommandPreprocessEvent e){
        String[] parts=e.getMessage().substring(1).split(" ",2);
        if(!allowed(e.getPlayer(),parts[0])){e.setCancelled(true);e.getPlayer().sendMessage(tr(e.getPlayer(),"§7Команда недоступна","§7Command unavailable"));return;}
        if(Set.of("gamemode","help","region","setwarp","delwarp","home","staffchat").contains(parts[0].toLowerCase(Locale.ROOT))){
            e.setMessage("/mayak:"+e.getMessage().substring(1));return;
        }
        String target=getConfig().getString("aliases."+parts[0].toLowerCase(Locale.ROOT),"");
        if(parts[0].equalsIgnoreCase("v")){e.setMessage("/mayak:vanish");return;}
        
        if(parts[0].equalsIgnoreCase("gui")&&parts.length>1&&parts[1].equalsIgnoreCase("edit")){e.setMessage("/mayak:menuedit");return;}
        if(!target.isEmpty()&&getDescription().getCommands().containsKey(target))
            e.setMessage("/mayak:"+target+(parts.length>1?" "+parts[1]:""));
    }

    private boolean change(OfflinePlayer p,long amount) {
        try {
            Object response=economy.getMethod(amount>0?"depositPlayer":"withdrawPlayer",OfflinePlayer.class,double.class)
                .invoke(provider,p,(double)Math.abs(amount));
            return (boolean)response.getClass().getMethod("transactionSuccess").invoke(response);
        } catch(ReflectiveOperationException e){getLogger().severe(e.toString());return false;}
    }


    String currency(String[] a,int i){
        String c=a.length<=i?"coins":a[i];
        if(!Set.of("coins","tokens","crystals").contains(c))throw new IllegalArgumentException("coins | tokens | crystals");
        return c;
    }
    long amount(String s){long n=Long.parseLong(s);if(n<1||n>9007199254740991L)throw new IllegalArgumentException("1 … 9007199254740991");return n;}
    String wallet(UUID id,String c){return (c.equals("coins")?"wallet":c)+"."+id;}
    long funds(UUID id,String c){return data.getLong(wallet(id,c),c.equals("coins")?Math.max(0,getConfig().getLong("starting-balance",100)):0);}
    long total(OfflinePlayer p,String c){
        if(provider!=null&&c.equals("coins"))try{return ((Double)economy.getMethod("getBalance",OfflinePlayer.class).invoke(provider,p)).longValue();}
        catch(Exception e){throw new IllegalArgumentException("Vault unavailable");}
        return funds(p.getUniqueId(),c);
    }
    String balance(Player p){return ""+total(p,"coins");}
    void adjust(OfflinePlayer p,String c,long delta,String why){
        long next=Math.addExact(total(p,c),delta);
        if(next<0||next>9007199254740991L)throw new IllegalArgumentException("Недостаточно средств или лимит / Balance limit");
        if(provider!=null&&c.equals("coins")){
            if(delta!=0&&!change(p,delta))throw new IllegalArgumentException("Vault failed");
        }else data.set(wallet(p.getUniqueId(),c),next);
        append("log."+p.getUniqueId(),java.time.LocalDate.now()+" "+why+" "+delta+" "+c);
    }
    void eco(CommandSender sender,String[] a){
        if(a.length==2 && !a[0].equals("reset"))a=new String[]{"give",a[0],a[1]};
        Player p=online(arg(a,1));String c=currency(a,a[0].equals("reset")?2:3);
        long delta=switch(a[0]){
            case "reset" -> -total(p,c);
            case "give" -> amount(arg(a,2));
            case "take" -> -amount(arg(a,2));
            case "set" -> (arg(a,2).equals("0")?0:amount(a[2]))-total(p,c);
            default -> throw new IllegalArgumentException("/eco give|take|set|reset");
        };
        adjust(p,c,delta,"eco");say(sender,p.getName()+" "+total(p,c)+" "+c);
    }
    record Pay(UUID to,String c,long n,long until){}
    final Map<UUID,Pay> payments=new HashMap<>();
    void money(Player p,String cmd,String[] a){
        String k=key(p);
        switch(cmd){
            case "balance","bal" -> {
                Player q=a.length==0?p:online(a[0]);
                say(p,q.getName()+" • "+balance(q)+" coins • "+total(q,"tokens")+" tokens • "+total(q,"crystals")+" crystals");
            }
            case "paytoggle" -> toggle(p,"blockPay");
            case "pay","payconfirm" -> {
                Pay tx;
                if(cmd.equals("pay")){
                    Player q=online(arg(a,0));long n=amount(arg(a,1));
                    tx=new Pay(q.getUniqueId(),currency(a,2),n,now()+60000);
                    if(n>=getConfig().getLong("confirm-from",1000)){
                        payments.put(p.getUniqueId(),tx);say(p,"/payconfirm • "+q.getName()+" "+n+" "+tx.c);return;
                    }
                }else tx=payments.remove(p.getUniqueId());
                if(tx==null||tx.until<now())throw new IllegalArgumentException("Expired");
                Player q=Bukkit.getPlayer(tx.to);
                if(q==null||p.equals(q)||flag(q,"blockPay"))throw new IllegalArgumentException("Перевод недоступен / Unavailable");
                adjust(p,tx.c,-tx.n,"→ "+q.getName());
                try{adjust(q,tx.c,tx.n,"← "+p.getName());}
                catch(RuntimeException e){adjust(p,tx.c,tx.n,"refund");throw e;}
                say(q,"+"+tx.n+" "+tx.c+" • "+p.getName());say(p,"OK");
            }
            case "transactions" -> lines(p,"Transactions","log."+p.getUniqueId(),0);
            case "bank" -> {
                String path=k+"bank";
                long n=data.getLong(path),days=Math.max(0,day()-data.getLong(path+"Day",day()));
                long interest=(long)(n*(getConfig().getDouble("interest-percent",1)/100.0)*days);
                n=Math.addExact(n,interest);
                if(a.length>0){
                    long x=amount(arg(a,1));
                    if(a[0].equals("withdraw"))x=-x;
                    else if(!a[0].equals("deposit"))throw new IllegalArgumentException("/bank deposit|withdraw N");
                    n=Math.addExact(n,x);
                    if(n<0)throw new IllegalArgumentException("Bank limit");
                    adjust(p,"coins",-x,"bank");
                }
                data.set(path,n);data.set(path+"Day",day());save();say(p,"Bank • "+n+" coins");
            }
            case "baltop" -> {
                var ids=data.getConfigurationSection("names");
                if(ids!=null)ids.getKeys(false).stream().map(UUID::fromString)
                    .sorted(Comparator.comparingLong((UUID id)->rankBalance(id)).reversed()).limit(10)
                    .forEach(id->say(p,data.getString("names."+id)+" • "+rankBalance(id)));
            }
            case "graph" -> {
                var hist=data.getLongList("totals");
                long max=Math.max(1,hist.stream().mapToLong(Long::longValue).max().orElse(1));
                StringBuilder b=new StringBuilder("§b");
                for(long n:hist)b.append("▁▂▃▄▅▆▇█".charAt(Math.clamp((int)(7.0*n/max),0,7)));
                say(p,b+" §f"+(hist.isEmpty()?"1 min…":hist.getLast()+" coins / min samples"));
            }
        }
    }
    long rankBalance(UUID id){return provider==null?funds(id,"coins"):total(Bukkit.getOfflinePlayer(id),"coins");}
    final Set<UUID> active=new HashSet<>();
    void minute(){
        if(enabled("social"))for(Player user:Bukkit.getOnlinePlayers())if(!flag(user,"afk")&&active.contains(user.getUniqueId())){clans.xp(user,cfg("community").getInt("clan.xp-per-minute",1));String g=clans.group(user.getUniqueId());if(!g.isBlank())community.inc(clans.root(g)+"activity");}
        if(!enabled("economy")){active.clear();return;}
        for(var p:Bukkit.getOnlinePlayers()){
            String k=key(p)+"time"+day();
            if(!flag(p,"afk")&&active.contains(p.getUniqueId())){
                
                int t=data.getInt(k)+1;
                if(t==getConfig().getInt("active-minutes",30))adjust(p,"coins",clans.bonus(p,getConfig().getLong("salary",50)),"salary");
                data.set(k,t);
            }
        }
        active.clear();
        var ids=data.getConfigurationSection("names");
        if(ids==null)return;
        long sum=ids.getKeys(false).stream().map(UUID::fromString).mapToLong(this::rankBalance).sum();
        var list=data.getLongList("totals");list.add(sum);while(list.size()>60)list.remove(0);
        data.set("totals",list);save();
    }


    void lines(Player p,String title,String path,int page){
        if((path.startsWith("cases.")||path.startsWith("history."))&&!admin(p))return;
        if(path.startsWith("clans.")&&!path.equals("clans."+clans.group(p.getUniqueId())+".ledger"))return;
        List<String> list=data.getStringList(path);Collections.reverse(list);
        Panel m=new Panel(title);
        for(int i=page*27;i<Math.min(list.size(),page*27+27);i++){
            String line=list.get(i);
            m.button(i%27,Material.PAPER,"#"+(list.size()-i),line,()->say(p,line));
        }
        m.button(31,Material.BARRIER,word(p,"button-close"),"",p::closeInventory);
        if(page>0)m.button(27,Material.ARROW,"←","",()->lines(p,title,path,page-1));
        if(list.size()>page*27+27)m.button(35,Material.ARROW,"→","",()->lines(p,title,path,page+1));
        show(p,m);
    }
    List<ItemStack> contents(String name){
        var items=new ArrayList<ItemStack>();
        String path="custom."+name;
        if(data.contains(path)){for(Object o:data.getList(path))if(o instanceof ItemStack i)items.add(i.clone());}
        else {
            var sec=getConfig().getConfigurationSection("kits."+name+".items");
            if(sec!=null)for(String mat:sec.getKeys(false))items.add(new ItemStack(Material.valueOf(mat),sec.getInt(mat)));
        }
        if(items.isEmpty()||items.size()>27)throw new IllegalArgumentException("Kit: 1–27 items");
        return items;
    }
    long remaining(Player p,String n){
        String path="claimed."+p.getUniqueId()+"."+n;
        long until=data.getLong(path);
        if(until==Long.MAX_VALUE)return until;
        long interval=1000L*Math.max(0,getConfig().getInt("kits."+n+".seconds",86400));
        return Math.max(0,Math.min(until-now(),interval));
    }
    void claim(Player p,String n,boolean first){
        String path="kits."+n+".";
        if(getConfig().getBoolean("rank-kits")&&!p.hasPermission("mayak.kit."+n))throw new IllegalArgumentException("No permission");
        if(remaining(p,n)>0)throw new IllegalArgumentException(kitTime(p,n));
        var items=contents(n);
        if(Arrays.stream(p.getInventory().getStorageContents()).filter(Objects::isNull).count()<items.size())throw new IllegalArgumentException("Inventory full");
        long price=getConfig().getLong(path+"price");
        if(!first&&getConfig().getBoolean("paid-kits")&&price>0)adjust(p,"coins",-price,"kit "+n);
        data.set("claimed."+p.getUniqueId()+"."+n,getConfig().getBoolean(path+"once")?Long.MAX_VALUE:now()+1000L*getConfig().getInt(path+"seconds",86400));
        save();items.forEach(i->p.getInventory().addItem(i));say(p,"+ "+n);
    }
    void kitPanel(Player p,String n,List<ItemStack> items,boolean edit){
        Panel m=new Panel(n);
        for(int i=0;i<items.size();i++){int index=i;m.inventory.setItem(i,items.get(i).clone());
            if(edit)m.actions.put(i,()->{items.remove(index);kitPanel(p,n,items,true);});}
        if(edit){
            m.button(28,Material.CHEST,"Copy inventory","Копировать инвентарь",()->kitPanel(p,n,copy(p),true));
            m.button(32,Material.LIME_DYE,"Save","Сохранить",()->{
                if(!items.isEmpty()&&admin(p)){data.set("custom."+n,items);save();p.closeInventory();}
            });
        }else {
            long cost=getConfig().getBoolean("paid-kits")?getConfig().getLong("kits."+n+".price"):0;
            m.button(31,Material.EMERALD,tr(p,"Получить","Claim"),cost+" coins • "+kitTime(p,n),()->run(p,"kit",n));
        }
        show(p,m);
    }
    ArrayList<ItemStack> copy(Player p){
        var list=new ArrayList<ItemStack>();
        for(var i:p.getInventory().getStorageContents())if(i!=null&&!i.getType().isAir())list.add(i.clone());
        if(list.isEmpty()||list.size()>27)throw new IllegalArgumentException("1–27 items");return list;
    }
    void rewards(Player p,String cmd,String[] a){
        String k=key(p);
        switch(cmd){
            case "daily" -> {
                long d=data.getLong(k+"daily");
                if(d>=day())throw new IllegalArgumentException(word(p,"dailyWait")+" "+duration(p,86400000L-now()%86400000L));
                int streak=d==day()-1?data.getInt(k+"streak")+1:1;
                long reward=getConfig().getLong("daily-base",25)*Math.min(7,streak);
                adjust(p,"coins",reward,"daily");data.set(k+"daily",day());data.set(k+"streak",streak);save();hub.notice(p.getUniqueId(),"Ежедневная награда +"+reward+" • серия "+streak);
            }
            case "promo" -> {
                String code=slug(arg(a,0));long n=getConfig().getLong("promos."+code);
                if(n<=0||flag(p,"promo."+code))throw new IllegalArgumentException("Invalid promo");
                adjust(p,"coins",n,"promo");data.set(k+"promo."+code,true);save();say(p,"+"+n);
            }
            case "kit" -> { if(a.length==0){rewards(p,"kits",a);return;}
                String n=slug(a[0]);
                if(n.equals("create")||n.equals("edit")){
                    if(!admin(p))throw new IllegalArgumentException("No permission");
                    String name=slug(arg(a,1));audit(p,"kit "+n+" "+name);
                    if(n.equals("create")){data.set("custom."+name,copy(p));save();say(p,"OK");}
                    else kitPanel(p,name,contents(name),true);
                }else claim(p,n,false);
            }
            case "kits" -> {
                var names=new TreeSet<String>();
                if(getConfig().isConfigurationSection("kits"))names.addAll(getConfig().getConfigurationSection("kits").getKeys(false));
                if(data.contains("custom"))names.addAll(data.getConfigurationSection("custom").getKeys(false));
                Panel m=new Panel(tr(p,"Наборы","Kits"));int i=0;
                for(String n:names.stream().limit(36).toList())m.button(i++,Material.CHEST,n,kitTime(p,n),()->kitPanel(p,n,contents(n),false));
                show(p,m);
            }
        }
    }


    final Map<UUID,UUID> replies=new HashMap<>(), invites=new HashMap<>(), parties=new HashMap<>();
    final Set<UUID> frozen=java.util.concurrent.ConcurrentHashMap.newKeySet(), vanished=new HashSet<>(), spies=new HashSet<>();
    final Map<UUID,String> lastChat=new HashMap<>();
    boolean blocked(Player p){return data.getLong(key(p)+"mute")>now()||frozen.contains(p.getUniqueId());}
    void social(Player p,String c,String[] a){
        UUID id=p.getUniqueId();
        if(blocked(p)&&Set.of("msg","r","mail","party").contains(c))throw new IllegalArgumentException("Muted");
        switch(c){
            case "discord","site","rules" -> rich(p,getConfig().getString("messages."+c,c));
            case "afk" -> {activity.put(p.getUniqueId(),now());toggle(p,"afk");}
            case "ignore" -> toggle(p,"ignore."+online(arg(a,0)).getUniqueId());

            case "msg","r" -> {
                Player q=c.equals("msg")?online(arg(a,0)):Bukkit.getPlayer(replies.getOrDefault(id,id));
                if(q==null||q==p||flag(q,"ignore."+id)||!p.canSee(q))throw new IllegalArgumentException("Unavailable");
                String msg=p.getName()+" → "+q.getName()+" • "+rest(a,c.equals("msg")?1:0);
                hub.notice(q.getUniqueId(),"Личное • "+msg);say(p,msg);replies.put(id,q.getUniqueId());replies.put(q.getUniqueId(),id);
                for(var s:Bukkit.getOnlinePlayers())if(spies.contains(s.getUniqueId())&&admin(s)){
                    say(s,"Spy "+msg);audit(s,"spy read "+p.getName()+" → "+q.getName());
                }
            }
            case "mail" -> {
                if(a.length==0){lines(p,"Mail",key(p)+"mail",0);return;}
                var names=data.getConfigurationSection("names");
                for(String uuid:names.getKeys(false))if(names.getString(uuid).equalsIgnoreCase(a[0])&&!data.getBoolean("user."+uuid+".ignore."+id)){
                    hub.notice(UUID.fromString(uuid),"Письмо от "+p.getName()+" • /mail");append("user."+uuid+".mail",p.getName()+" • "+rest(a,1));say(p,"OK");return;
                }
                say(p,"Unknown");
            }
            case "friends" -> {
                if(a.length==0){
                    var section=data.getConfigurationSection(key(p)+"friends");
                    if(section!=null)for(String who:section.getKeys(false))if(section.getBoolean(who))say(p,data.getString("names."+who,who));
                    return;
                }
                Player q=online(a[0]);UUID other=q.getUniqueId();
                if(p==q)return;
                if(flag(p,"friends."+other)||flag(p,"ask."+other)){
                    boolean yes=!flag(p,"friends."+other);
                    data.set(key(p)+"friends."+other,yes);data.set(key(q)+"friends."+id,yes);
                    data.set(key(p)+"ask."+other,null);data.set(key(q)+"ask."+id,null);say(p,"Friends "+yes);say(q,"Friends "+yes);
                }else{data.set(key(q)+"ask."+id,true);say(q,"/friends "+p.getName());say(p,"OK");}
                save();
            }
            case "party" -> {
                switch(arg(a,0)){
                    case "invite" -> {Player q=online(arg(a,1));invites.put(q.getUniqueId(),parties.computeIfAbsent(id,u->UUID.randomUUID()));say(q,"/party join • "+p.getName());}
                    case "join" -> {if(invites.containsKey(id))parties.put(id,invites.remove(id));}
                    case "leave" -> parties.remove(id);
                    default -> {if(parties.containsKey(id))for(var q:Bukkit.getOnlinePlayers())if(parties.get(id).equals(parties.get(q.getUniqueId()))&&!flag(q,"ignore."+id))say(q,"Party "+p.getName()+" • "+rest(a,0));}
                }
            }
        }
    }
    String affix(Player p,String field){
        var plugin=Bukkit.getPluginManager().getPlugin("J2KPerms");
        if(plugin!=null&&plugin.isEnabled()){
            var cfg=plugin.getConfig();
            if(field.equals("suffix")&&cfg.contains("suffixes."+p.getUniqueId()))return color(cfg.getString("suffixes."+p.getUniqueId()));
            if(field.equals("prefix")&&cfg.contains("prefixes."+p.getUniqueId()))return color(cfg.getString("prefixes."+p.getUniqueId()));
            String group=cfg.getString("users."+p.getUniqueId(),"default");
            String value=cfg.getString("groups."+group+"."+field,"");
            if(!group.equals("default")||!installed("LuckPerms"))return ChatColor.translateAlternateColorCodes('&',value);
        }
        if(installed("LuckPerms"))try{
            Object api=Class.forName("net.luckperms.api.LuckPermsProvider").getMethod("get").invoke(null);
            Object adapter=Class.forName("net.luckperms.api.LuckPerms").getMethod("getPlayerAdapter",Class.class).invoke(api,Player.class);
            Object meta=Class.forName("net.luckperms.api.platform.PlayerAdapter").getMethod("getMetaData",Object.class).invoke(adapter,p);
            Object value=Class.forName("net.luckperms.api.cacheddata.CachedMetaData").getMethod(field.equals("prefix")?"getPrefix":"getSuffix").invoke(meta);
            if(value!=null)return ChatColor.translateAlternateColorCodes('&',value.toString());
        }catch(Exception ignored){}
        return "";
    }
    String display(Player p,String fmt){return ChatColor.translateAlternateColorCodes('&',fmt).replace("{prefix}",affix(p,"prefix")).replace("{suffix}",affix(p,"suffix")).replace("{name}",p.getDisplayName());}
    private volatile boolean chatModule=true;
    private final Map<UUID,Long> muteSnapshot=new java.util.concurrent.ConcurrentHashMap<>();
    private void chat(Player p,String text,org.bukkit.event.Cancellable event,Set<?> viewers){
        UUID id=p.getUniqueId();
        var action=input.remove(id);
        boolean staff=staffMode.contains(id);
        if(action==null && !staff && !chatModule && !frozen.contains(id) && muteSnapshot.getOrDefault(id,0L)<=now())return;
        event.setCancelled(true);
        var recipients=viewers.stream().filter(Player.class::isInstance).map(Player.class::cast).toList();
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || Bukkit.getPlayer(id)!=p)return;
            awake(p);
            if(action!=null){if(!text.equalsIgnoreCase("cancel"))guard(p,()->action.accept(text));return;}
            if(blocked(p))return;
            if(staff){if(staffMode.contains(id))staffMessage(p,text);return;}
            if(chatModule)sendChat(p,text,recipients);
        });
    }
    private void sendChat(Player p,String msg,java.util.List<Player> recipients){
        UUID id=p.getUniqueId();
        if(clocks.getOrDefault(key(p)+"chat",0L)>now() || (msg.equals(lastChat.get(id))&&clocks.getOrDefault(key(p)+"repeat",0L)>now()))return;
        clocks.put(key(p)+"chat",now()+getConfig().getLong("chat-delay."+groupName(p),900));clocks.put(key(p)+"repeat",now()+10000);lastChat.put(id,msg);
        if(getConfig().getBoolean("block-links",false)&&msg.toLowerCase(Locale.ROOT).matches(".*(https?://|www[.]).*")){say(p,tr(p,"Ссылки отключены","Links disabled"));return;}
        if(getConfig().getBoolean("block-caps",false)&&msg.length()>=10&&msg.chars().filter(Character::isUpperCase).count()>msg.length()*0.7){say(p,tr(p,"Отключите Caps Lock","Turn off Caps Lock"));return;}
        boolean global=msg.startsWith("!")||data.getBoolean(key(p)+"global");if(msg.startsWith("!"))msg=msg.substring(1);
        msg=ChatColor.stripColor(msg);
        if(p.hasPermission("j2k.chat.color"))msg=msg.replaceAll("(?i)&([a-f0-9r])","§$1");
        if(p.hasPermission("j2k.chat.magic"))msg=msg.replaceAll("(?i)&k","§k");
        if(p.hasPermission("j2k.chat.bold"))msg=msg.replaceAll("(?i)&l","§l");
        String head=format(p,cfg("display").getString(global?"chat.global":"chat.local","{tag}{name} &8› &f"),zone(p));
        double radius=getConfig().getDouble("chat-radius",100);
        for(Player q:recipients){if(!q.isOnline())continue;
            if(flag(q,"ignore."+id)||!q.canSee(p))continue;
            if(!global&&(p.getWorld()!=q.getWorld()||p.getLocation().distanceSquared(q.getLocation())>radius*radius))continue;
            String tag="@"+q.getName();
            if(msg.contains(tag))sound(q,"click");
            q.sendMessage(head+msg.replace(tag,"§e"+tag+"§f"));
        }
        getLogger().info(p.getName()+" "+msg);
    }
    void remember(Player p){
        data.set("names."+p.getUniqueId(),p.getName());save();

        for(UUID id:vanished){Player q=Bukkit.getPlayer(id);if(q!=null&&!admin(p))p.hidePlayer(this,q);}
    }
    @EventHandler public void login(org.bukkit.event.player.PlayerLoginEvent e){
        var p=e.getPlayer();
        if(data.getLong(key(p)+"ban")>now()||(data.getBoolean("maintenance")&&!admin(p)))
            e.disallow(org.bukkit.event.player.PlayerLoginEvent.Result.KICK_OTHER,data.getBoolean("maintenance")?maintenanceText():"Access restricted");
    }
    @EventHandler public void join(org.bukkit.event.player.PlayerJoinEvent e){
        var p=e.getPlayer();muteSnapshot.put(p.getUniqueId(),data.getLong(key(p)+"mute"));remember(p);activity.put(p.getUniqueId(),now());data.set(key(p)+"afk",false);reports.notifyAuthor(p);community.sync(p);community.restore(p);
        if(!getConfig().getString("redis-uri","").isEmpty())arrival(p);
        e.setJoinMessage(null);
        if(!p.hasPlayedBefore()&&enabled("rewards")&&!getConfig().getString("starter","start").isBlank())
            guard(p,()->claim(p,slug(getConfig().getString("starter","start")),true));
    }
    @EventHandler public void quit(PlayerQuitEvent e){
        var p=e.getPlayer();UUID id=p.getUniqueId();
        hub.editing.remove(id);community.sync(p);community.restore(p);vanished.remove(id);e.setQuitMessage(null);activeMenus.remove(id);staffMode.remove(id);clickTimes.remove(id);activity.remove(id);active.remove(id);
        release(p);corners.remove(id);spies.remove(id);input.remove(id);muteSnapshot.remove(id);payments.remove(id);cancel(p);back.remove(id);requests.remove(id);requests.values().removeIf(r->r.from.equals(id));
    }


    void staff(Player p,String c,String[] a){
        var w=p.getWorld();UUID id=p.getUniqueId();
        switch(c){
            case "day","night" -> w.setTime(c.equals("day")?1000:13000);
            case "sun","rain" -> {w.setThundering(false);w.setStorm(c.equals("rain"));}
            case "ptime" -> {if(arg(a,0).equals("reset"))p.resetPlayerTime();else p.setPlayerTime(Long.parseLong(a[0]),false);}
            case "pweather" -> {if(arg(a,0).equals("reset"))p.resetPlayerWeather();else p.setPlayerWeather(a[0].equals("rain")?WeatherType.DOWNFALL:WeatherType.CLEAR);}
            case "ext" -> p.setFireTicks(0);
            case "suicide" -> p.setHealth(0);
            case "tphere" -> travel(online(arg(a,0)),p.getLocation());
            case "menuedit" -> layout(p,null);
            case "admin" -> adminPanel(p);
            case "socialspy" -> {if(!spies.add(id))spies.remove(id);say(p,"Spy "+spies.contains(id));}
            case "vanish" -> {
                if(!vanished.add(id))vanished.remove(id);
                for(var q:Bukkit.getOnlinePlayers())if(!admin(q)){if(vanished.contains(id))q.hidePlayer(this,p);else q.showPlayer(this,p);}
                say(p,"Vanish "+vanished.contains(id));
            }
            case "invsee","ecsee" -> {
                Player q=online(arg(a,0));Panel m=new Panel(q.getName());
                var inv=c.equals("invsee")?q.getInventory().getStorageContents():q.getEnderChest().getContents();
                for(int i=0;i<inv.length;i++)if(inv[i]!=null)m.inventory.setItem(i,inv[i].clone());
                show(p,m);
            }
            case "reports" -> reports.open(p,a);
            case "history" -> lines(p,"History","history."+known(arg(a,0)),0);
            case "staffchat" -> staffMessage(p,rest(a,0));
            case "maintenance" -> {data.set("maintenance",!data.getBoolean("maintenance"));save();say(p,"Maintenance "+data.getBoolean("maintenance"));}
            case "clearchat" -> Bukkit.broadcastMessage("\n".repeat(100));
            case "clearlag" -> {
                int count=0;
                for(var item:w.getEntitiesByClass(org.bukkit.entity.Item.class))
                    if(item.getTicksLived()>20L*Math.max(1,getConfig().getInt("clear-age-seconds",240))&&item.getCustomName()==null){item.remove();count++;}
                say(p,"Items: "+count);
            }
            case "gamemode","gmc","gms","gmsp","gma" -> gameMode(p,c,a);
            case "clear" -> {
                Player q=a.length==0?p:online(a[0]);String token=key(p)+"clear."+q.getUniqueId();
                if(a.length==2&&a[1].equals("confirm")&&clocks.getOrDefault(token,0L)>now()){clocks.remove(token);
                    try{
                        var snapshot=new YamlConfiguration();snapshot.set("version",Bukkit.getBukkitVersion());snapshot.set("items",Arrays.asList(q.getInventory().getContents()));
                        snapshot.save(new File(getDataFolder(),"backups/clear-"+q.getUniqueId()+"-"+now()+".yml"));
                    }catch(IOException ex){throw new IllegalArgumentException(ex.toString());}
                    q.getInventory().clear();}
                else{clocks.put(token,now()+15000);say(p,"/mayak:clear "+q.getName()+" confirm");}
            }
            case "sudo" -> {
                Player q=online(arg(a,0));String cmd=slug(arg(a,1));
                if(!getConfig().getStringList("sudo-allowed").contains(cmd)||!Set.of("menu","homes","balance","warps","kits","graph").contains(cmd))throw new IllegalArgumentException("Denied");
                run(q,cmd);
            }
            default -> {
                UUID target=known(arg(a,0));Player q=Bukkit.getPlayer(target);
                String path="user."+target+".";
                long until=c.startsWith("temp")?Math.addExact(now(),Math.multiplyExact(amount(arg(a,1)),60000L)):Long.MAX_VALUE;
                String note=c+" "+String.join(" ",a);
                switch(c){
                    case "freeze" -> {if(!frozen.add(target))frozen.remove(target);say(p,"Freeze "+frozen.contains(target));}
                    case "unban","unmute" -> {data.set(path+c.substring(2),null);if(c.equals("unmute"))muteSnapshot.remove(target);}
                    case "mute","tempmute" -> {data.set(path+"mute",until);muteSnapshot.put(target,until);}
                    case "ban","tempban" -> {data.set(path+"ban",until);if(q!=null)q.kickPlayer(note);}
                    case "kick" -> online(a[0]).kickPlayer(note);
                    case "warn" -> say(online(a[0]),note);
                    default -> throw new IllegalArgumentException("Unknown command");
                }
                if(Set.of("mute","tempmute","ban","tempban","kick","warn").contains(c)){community.inc("staffStats."+id+".actions");hub.discord("punishment",p.getName()+" • "+note);}
                append("history."+target,java.time.Instant.now()+" "+p.getName()+" "+note);say(p,"OK");
            }
        }
    }
    UUID known(String name){
        var q=Bukkit.getPlayerExact(name);if(q!=null)return q.getUniqueId();
        var sec=data.getConfigurationSection("names");
        if(sec!=null)for(String id:sec.getKeys(false))if(name.equalsIgnoreCase(sec.getString(id)))return UUID.fromString(id);
        throw new IllegalArgumentException("Unknown player");
    }


    void guard(Player p,Runnable r){try{r.run();}catch(RuntimeException e){say(p,String.valueOf(e.getMessage()));}}
    static final Map<String,Material> THEMES=Map.of("light",Material.WHITE_STAINED_GLASS_PANE,"dark",Material.BLACK_STAINED_GLASS_PANE,
        "sea",Material.CYAN_STAINED_GLASS_PANE,"gold",Material.YELLOW_STAINED_GLASS_PANE,"purple",Material.PURPLE_STAINED_GLASS_PANE);
    void style(Player p,String cmd,String[] a){
        if(cmd.equals("lang")){
            if(!getConfig().getBoolean("allow-language-change",true)){say(p,word(p,"fixed"));return;}
            String lang=arg(a,0).toLowerCase(Locale.ROOT);
            if(!Set.of("ru","en","auto").contains(lang))throw new IllegalArgumentException("/lang ru|en|auto");
            data.set(key(p)+"language",lang.equals("auto")?null:lang);save();refresh(p);open(p,"menu",0);return;
        }
        if(!THEMES.containsKey(arg(a,0)))throw new IllegalArgumentException(THEMES.keySet().toString());
        data.set(key(p)+"theme",a[0]);save();open(p,"menu",0);
    }
    final Map<String,YamlConfiguration> files=new HashMap<>();
    final Map<UUID,org.bukkit.scoreboard.Scoreboard> boards=new HashMap<>();
    final Map<UUID,Location> corners=new HashMap<>();
    YamlConfiguration cfg(String name){return files.get(name);}
    void loadStyle() throws Exception {
        chatModule=enabled("chat"); InterfaceSkin.load(this);
        Map<String,YamlConfiguration> next=new HashMap<>();
        for(String name:List.of("display","regions","admin","ru","en","community","rift","guide")){
            File f=new File(getDataFolder(),name+".yml");
            if(!f.exists())saveResource(f.getName(),false);
            var y=new YamlConfiguration();y.load(f);
            if(name.equals("display")&&y.getStringList("tab.header").contains("&7{online} &8/ &7{max}   &8•   &b{ping} ms")){y.set("tab.header",y.getStringList("tab.header").stream().map(line->line.equals("&7{online} &8/ &7{max}   &8•   &b{ping} ms")?line+"   &8•   &a{tps} TPS":line).toList());y.save(f);}
            if(name.equals("ru")||name.equals("en")){
                try(var in=new InputStreamReader(getResource(f.getName()),java.nio.charset.StandardCharsets.UTF_8)){
                    var defaults=YamlConfiguration.loadConfiguration(in);boolean changed=false;
                    for(String k:defaults.getKeys(false))if((k.startsWith("region-")||k.endsWith("-clan")||k.endsWith("-help")||k.startsWith("button-")||k.startsWith("hint-"))&&!y.contains(k)){y.set(k,defaults.get(k));changed=true;}
                    if(changed)y.save(f);
                }
            }
            next.put(name,y);
        }
        files.putAll(next);
    }
    public boolean english(Player p){
        if(getConfig().getBoolean("allow-language-change",true)&&data.contains(key(p)+"language"))
            return "en".equals(data.getString(key(p)+"language"));
        String language=getConfig().getString("language","ru");return language.equalsIgnoreCase("auto")?!p.getLocale().startsWith("ru"):language.equalsIgnoreCase("en");
    }
    String word(Player p,String name){
        return color(cfg(english(p)?"en":"ru").getString(name,name));
    }
    String color(String s){return ChatColor.translateAlternateColorCodes('&',s);}
    String groupName(Player p){
        var plugin=Bukkit.getPluginManager().getPlugin("J2KPerms");
        return plugin==null?"default":plugin.getConfig().getString("users."+p.getUniqueId(),"default");
    }
    boolean donateEnabled(){
        var plugin=Bukkit.getPluginManager().getPlugin("J2KPerms");
        try{return plugin!=null&&plugin.isEnabled()&&(boolean)plugin.getClass().getMethod("donateEnabled").invoke(plugin);}catch(Exception e){return false;}
    }
    String decoration(Player p){
        var plugin=Bukkit.getPluginManager().getPlugin("J2KPerms");
        try{if(plugin!=null&&plugin.isEnabled())return (String)plugin.getClass().getMethod("decoration",Player.class).invoke(plugin,p);}catch(Exception ignored){}
        return "";
    }
    String tag(Player p){
        String group=groupName(p);
        String tag=affix(p,"prefix");
        if(group.equals("default")&&tag.equals("§7")||tag.isBlank()||cfg("display").getBoolean("tab.override-tags"))
            tag=cfg("display").getString("tab.tags."+group,tag);
        if(tag.isBlank())tag="&7["+group+"] ";
        return clans.badge(clans.group(p.getUniqueId()))+decoration(p)+color(tag.replace("{default}",word(p,"player")));
    }
    record Zone(String name,String owner){}
    Zone zone(Player p){
        var plot=claims==null?null:claims.at(p.getLocation());
        if(plot!=null)return new Zone(word(p,"plot")+" "+plot.size(),claims.name(plot));
        Location l=p.getLocation();
        Zone best=new Zone(word(p,"wild"),"—");
        var areas=cfg("regions").getConfigurationSection("regions");
        int priority=Integer.MIN_VALUE;
        if(areas!=null)for(String name:areas.getKeys(false)){
            var area=areas.getConfigurationSection(name);
            if(area==null||!p.getWorld().getName().equals(area.getString("world")))continue;
            var min=area.getIntegerList("min");var max=area.getIntegerList("max");
            if(min.size()!=3||max.size()!=3)continue;
            int[] xyz={l.getBlockX(),l.getBlockY(),l.getBlockZ()};
            boolean inside=true;
            for(int i=0;i<3;i++)if(xyz[i]<min.get(i)||xyz[i]>max.get(i))inside=false;
            int rank=area.getInt("priority");
            if(inside&&rank>priority){
                best=new Zone(name,area.getString("owner","—"));priority=rank;
            }
        }
        return best;
    }
    void region(Player p,String[] a)throws IOException{
        var id=p.getUniqueId();String cmd=arg(a,0);
        if(cmd.equals("pos1")){corners.put(id,p.getLocation());say(p,"✓ pos1");return;}
        var y=cfg("regions");
        String path="regions."+slug(arg(a,1));
        if(cmd.equals("remove"))y.set(path,null);
        else if(cmd.equals("set")){
            var l=corners.get(id);var b=p.getLocation();
            if(l==null||l.getWorld()!=b.getWorld())throw new IllegalArgumentException("/mregion pos1");
            String owner=slug(arg(a,2));
            y.set(path+".world",p.getWorld().getName());y.set(path+".owner",owner);
            y.set(path+".min",List.of(Math.min(l.getBlockX(),b.getBlockX()),Math.min(l.getBlockY(),b.getBlockY()),Math.min(l.getBlockZ(),b.getBlockZ())));
            y.set(path+".max",List.of(Math.max(l.getBlockX(),b.getBlockX()),Math.max(l.getBlockY(),b.getBlockY()),Math.max(l.getBlockZ(),b.getBlockZ())));
        }else throw new IllegalArgumentException("/mregion pos1 | set <id> <owner> | remove <id>");
        y.save(new File(getDataFolder(),"regions.yml"));say(p,"OK");
    }
    String format(Player p,String template,Zone z){
        int minutes=p.getStatistic(Statistic.PLAY_ONE_MINUTE)/1200;
        String time=minutes/60+tr(p," ч "," h ")+minutes%60+tr(p," мин"," min");
        return color(template).replace("{clan}",clans.name(clans.group(p.getUniqueId()))).replace("{tps}",tps).replace("{regions}",claims==null?"0":claims.count(p)+" / "+claims.limit(p)).replace("{name}",p.getDisplayName()).replace("{tag}",tag(p)).replace("{suffix}",affix(p,"suffix"))
            .replace("{rank}",groupName(p)).replace("{ping}",""+p.getPing())
            .replace("{world}",p.getWorld().getName()).replace("{region}",z.name()).replace("{owner}",z.owner())
            .replace("{online}",""+Bukkit.getOnlinePlayers().stream().filter(p::canSee).count()).replace("{max}",""+Bukkit.getMaxPlayers())
            .replace("{balance}",balance(p)).replace("{time}",time)
            .replace("{rankLabel}",word(p,"rank")).replace("{timeLabel}",word(p,"time")).replace("{ownerLabel}",word(p,"owner"))
            .replace("{cash}",word(p,"cash")).replace("{local}",word(p,"local")).replace("{global}",word(p,"global"));
    }
    String duration(Player p,long ms){
        long n=Math.max(0,ms/1000);
        return (n>=3600?n/3600+tr(p," ч ","h "):"")+(n>=60?n/60%60+tr(p," мин ","m "):"")+n%60+tr(p," с","s");
    }
    boolean visibleBoard(Player p){
        return cfg("display").getBoolean("sidebar.enabled",true)&&data.getBoolean(key(p)+"sidebar",cfg("display").getBoolean("sidebar.default-visible",true));
    }
    void toggleBoard(Player p){
        data.set(key(p)+"sidebar",!visibleBoard(p));save();refresh(p);
        say(p,visibleBoard(p)?word(p,"boardOn"):word(p,"boardOff"));
    }
    void release(Player p){
        var board=boards.remove(p.getUniqueId());
        if(board!=null&&p.getScoreboard()==board)p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }
    void refresh(Player p){
        var style=cfg("display");Zone z=zone(p);
        if(style.getBoolean("tab.enabled")){
            String listName=format(p,style.getString("tab.name","{tag}{name}"),z)+(flag(p,"afk")?" §8[§7AFK§8]":"");if(!listName.equals(p.getPlayerListName()))p.setPlayerListName(listName);
            String base=style.contains("worlds."+p.getWorld().getName()+".header")?"worlds."+p.getWorld().getName():"tab";
            p.setPlayerListHeaderFooter(format(p,String.join("\n",style.getStringList(base+".header")),z),
                format(p,String.join("\n",style.getStringList(base+".footer")),z));
        }
        boolean show=visibleBoard(p);
        if(!show&&!style.getBoolean("tab.enabled")){release(p);return;}
        var board=boards.computeIfAbsent(p.getUniqueId(),id->Bukkit.getScoreboardManager().getNewScoreboard());
        for(var q:Bukkit.getOnlinePlayers()){
            String name=q.getName();
            var team=board.getEntryTeam(name);
            int i=style.getStringList("tab.order").indexOf(groupName(q));
            String sort=String.format(Locale.ROOT,"%03d",i<0?999:i)+q.getUniqueId().toString().substring(0,12);
            if(team!=null&&!team.getName().equals(sort)){team.unregister();team=null;}
            if(team==null){team=board.registerNewTeam(sort);team.addEntry(name);}
            String prefix="";
            if(!team.getPrefix().equals(prefix))team.setPrefix(prefix);
            String suffix="";
            if(!team.getSuffix().equals(suffix))team.setSuffix(suffix);
        }
        var objective=board.getObjective("mayak");
        if(show){
            String title=color(style.getString("sidebar.title","Mayak"));
            if(objective==null){
                objective=board.registerNewObjective("mayak",org.bukkit.scoreboard.Criteria.DUMMY,title);
                objective.setDisplaySlot(org.bukkit.scoreboard.DisplaySlot.SIDEBAR);
                try{var type=Class.forName("io.papermc.paper.scoreboard.numbers.NumberFormat");
                    objective.getClass().getMethod("numberFormat",type).invoke(objective,type.getMethod("blank").invoke(null));
                }catch(ReflectiveOperationException ignored){}
            }
            if(!objective.getDisplayName().equals(title))objective.setDisplayName(title);
            var lines=style.getStringList("sidebar.lines");
            for(int i=0;i<15;i++){
                String entry=ChatColor.values()[i].toString();
                if(i>=lines.size()){if(board.getEntries().contains(entry))board.resetScores(entry);continue;}
                var team=board.getTeam("line"+i);
                if(team==null){team=board.registerNewTeam("line"+i);team.addEntry(entry);}
                String line=format(p,lines.get(i),z);
                if(!team.getPrefix().equals(line))team.setPrefix(line);
                var score=objective.getScore(entry);
                if(score.getScore()!=15-i)score.setScore(15-i);
            }
        }else if(objective!=null)objective.unregister();
        if(p.getScoreboard()!=board)p.setScoreboard(board);
    }
    String tps="—";
    void refreshAll(){
        try{
            double[] values=(double[])Bukkit.getServer().getClass().getMethod("getTPS").invoke(Bukkit.getServer());
            tps=String.format(Locale.ROOT,"%.1f",Math.min(20,values[0]));
        }catch(ReflectiveOperationException ignored){tps="—";}
        for(Player p:Bukkit.getOnlinePlayers())try{refresh(p);}
        catch(Exception ex){if(getConfig().getBoolean("debug",false))getLogger().warning(ex.toString());}
    }
    void profile(Player p,Panel m,int slot){
        var z=zone(p);
        var item=m.inventory.getItem(slot);var meta=item.getItemMeta();
        if(meta instanceof org.bukkit.inventory.meta.SkullMeta skull)skull.setOwningPlayer(p);
        meta.setLore(List.of(format(p,"&7{rankLabel} &f{rank}",z),format(p,"&7{cash} &6{balance} ◆",z),
            "§c♥ §f"+(int)p.getHealth()+" §8• §b"+p.getPing()+" ms",format(p,"&7{timeLabel} &f{time}",z),
            "§7"+word(p,"homes")+" §f"+names(p,true).size()+" / "+limit(p),
            format(p,tr(p,"&7Регионы &b{regions}","&7Regions &b{regions}"),z),format(p,"&3⌖ &f{region}  &7{ownerLabel} &b{owner}",z)," ","§b"+tr(p,"Нажмите для просмотра профиля","Open profile")));
        item.setItemMeta(meta);
    }
    String kitTime(Player p,String n){
        long left=remaining(p,n);
        if(left<=0)return word(p,"ready");
        if(left>315360000000L)return word(p,"once");
        return word(p,"wait")+" "+duration(p,left+999);
    }
    void adminPanel(Player p){
        if(!admin(p))return;
        Panel m=new Panel(word(p,"admin"));hub.controls(p,m);m.design("admin",1,2,3,4,5,6,7);
        m.button(4,Material.SPYGLASS,"Модерация и управление","Наблюдение, наказания, статистика | Флаги, события и торговцы",()->community.staff(p,0));
        var section=cfg("admin").getConfigurationSection("buttons");
        int slot=10;
        for(var cmd:section.getKeys(false)){
            var line=section.getStringList(cmd);
            if(line.size()<3||slot>=35)continue;
            if(slot%9==8)slot+=2;
            Runnable action=()->{
                if(!admin(p))return;
                switch(cmd){
                    case "staffchat" -> ask(p,word(p,"staff"),v->{if(admin(p))run(p,"staffchat",v);});
                    case "mayak" -> run(p,"mayak","debug"); case "reload" -> run(p,"mayak","reload");
                    case "claims" -> run(p,"region");
                    case "perms" -> {p.closeInventory();p.performCommand("j2k");}
                    case "regions" -> run(p,"regioninfo");
                    case "preview" -> open(p,"menu",0);
                    case "language" -> {
                        getConfig().set("language",getConfig().getString("language","ru").equals("ru")?"en":"ru");
                        saveConfig();refreshAll();adminPanel(p);
                    }
                    default -> run(p,cmd);
                }
            };
            var icon=Material.matchMaterial(line.get(0));
            String hint=tr(p,line.get(2),word(p,"help-"+cmd)).replace("/claim ","/region ");
            if(cmd.equals("reports"))hint=reports.summary(p);
            if(cmd.equals("perms"))hint=tr(p,"Группы и теги | /j2k settings • /j2k help rights","Groups and tags | /j2k settings • /j2k help rights");
            if(cmd.equals("claims"))hint+=" | §b"+claims.plotsTotal()+tr(p," регионов • /region"," regions • /region");
            else if(!cmd.equals("perms"))hint+=" | §8/"+cmd;
            if(cmd.equals("language"))hint+=" • "+getConfig().getString("language","ru");
            if(cmd.equals("maintenance"))hint+=" • "+word(p,data.getBoolean("maintenance")?"active":"inactive");
            m.button(slot++,icon==null?Material.PAPER:icon,tr(p,line.get(1),word(p,"title-"+cmd)),hint,action);
        }
        show(p,m);
    }
    final Deque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    int layoutRevision;
    boolean available(Player p){
        if(!admin(p))return false;
        for(var entry:activeMenus.entrySet())if(entry.getValue().editor&&!entry.getKey().equals(p.getUniqueId())){
            say(p,tr(p,"Редактор занят","Editor busy"));return false;
        }
        return true;
    }
    void commitLayout(String yaml)throws Exception{
        var next=new YamlConfiguration();next.loadFromString(yaml);
        var dest=getDataFolder().toPath().resolve("menus.yml");
        java.nio.file.Files.copy(dest,dest.resolveSibling("menus.yml.bak"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        var tmp=dest.resolveSibling("menus.tmp");
        java.nio.file.Files.writeString(tmp,yaml);
        java.nio.file.Files.move(tmp,dest,java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        gui=next;layoutRevision++;
    }
    void restoreLayout(Player p,boolean back)throws Exception{
        if(!available(p))return;
        if(data.contains(draftKey(p)+"yaml")){say(p,"/mayak publish | /mayak discard");return;}
        var source=back?undo:redo;var dest=back?redo:undo;
        if(source.isEmpty()){say(p,tr(p,"История пуста","History empty"));return;}
        String current=gui.saveToString();commitLayout(source.peek());source.pop();dest.push(current);
        layout(p,null);
    }
    String draftKey(Player p){return "layoutDraft."+p.getUniqueId()+".";}
    YamlConfiguration working(Player p){
        String k=draftKey(p);
        if(!data.contains(k+"yaml"))return gui;
        try{var y=new YamlConfiguration();y.loadFromString(data.getString(k+"yaml"));return y;}
        catch(Exception ex){throw new IllegalArgumentException("Invalid draft /mayak discard");}
    }
    void startDraft(Player p){
        if(!available(p))return;
        String k=draftKey(p);
        if(!data.contains(k+"yaml")){
            String base=gui.saveToString();data.set(k+"base",base);data.set(k+"yaml",base);save();
        }
        layout(p,null);
    }
    void previewDraft(Player p){
        if(!available(p))return;
        var y=working(p);if(y==gui){say(p,"/mayak draft");return;}
        var m=new Panel(tr(p,"Предпросмотр","Preview"),45);m.editor=true;
        for(String key:y.getConfigurationSection("buttons").getKeys(false)){
            var b=y.getConfigurationSection("buttons."+key);
            Material mat=Material.matchMaterial(b.getString("icon","PAPER"));
            int slot=b.getInt("slot");if(slot<0||slot>=36)continue;
            m.button(slot,mat==null?Material.PAPER:mat,b.getString("title",key).replace("{balance}",balance(p)).replace("{player}",p.getName()),b.getString("hint",""),()->{});
        }
        m.button(36,Material.ARROW,"←","",()->layout(p,null));
        m.button(40,Material.LIME_CONCRETE,tr(p,"Опубликовать","Publish"),"/mayak publish",()->confirmDraft(p,true));
        m.button(44,Material.BARRIER,word(p,"button-close"),"",p::closeInventory);show(p,m);
    }
    void confirmDraft(Player p,boolean publish){
        if(!available(p))return;
        String k=draftKey(p);String yaml=data.getString(k+"yaml");
        if(yaml==null){say(p,"/mayak draft");return;}
        Panel m=new Panel(tr(p,"Подтверждение","Confirm"));m.editor=true;
        m.button(12,publish?Material.EMERALD:Material.TNT,publish?tr(p,"Опубликовать","Publish"):tr(p,"Удалить черновик","Discard draft"),publish?"/mayak undo":"/mayak discard",()->{
            if(!available(p)||!yaml.equals(data.getString(k+"yaml")))return;
            if(publish){
                String previous=gui.saveToString();
                if(!previous.equals(data.getString(k+"base"))){say(p,tr(p,"Меню уже изменилось. Черновик сохранён. Для сброса /mayak discard","Menu changed. Draft kept. /mayak discard"));return;}
                try{commitLayout(yaml);}catch(Exception ex){throw new IllegalArgumentException(ex.toString());}
                undo.push(previous);if(undo.size()>30)undo.removeLast();redo.clear();
            }
            data.set("layoutDraft."+p.getUniqueId(),null);save();audit(p,publish?"publish draft":"discard draft");p.closeInventory();say(p,"✓");
        });
        m.button(14,Material.ARROW,"←","",()->layout(p,null));show(p,m);
    }
    void layout(Player p,String selected){
        if(!available(p))return;
        int revision=layoutRevision;
        if(!admin(p))return;
        var editing=working(p);boolean draft=editing!=gui;
        Panel m=new Panel((draft?"✎ ":"")+(selected==null?word(p,"select"):word(p,"move")+" "+selected),45);m.editor=true;
        var buttons=editing.getConfigurationSection("buttons");
        if(draft){
            m.button(38,Material.SPYGLASS,tr(p,"Предпросмотр","Preview"),"/mayak preview",()->previewDraft(p));
            m.button(40,Material.LIME_CONCRETE,tr(p,"Опубликовать","Publish"),"/mayak publish",()->confirmDraft(p,true));
            m.button(42,Material.TNT,tr(p,"Удалить черновик","Discard draft"),"/mayak discard",()->confirmDraft(p,false));
        }else m.button(40,Material.WRITABLE_BOOK,tr(p,"Начать черновик","Start draft"),tr(p,"Сейчас изменения видны сразу | Создайте черновик для работы без публикации","Currently live | Start a draft for private changes"),()->startDraft(p));
        m.button(44,Material.BARRIER,word(p,"button-close"),"",p::closeInventory);
        for(int i=0;i<36;i++){
            int slot=i;
            String at=buttons.getKeys(false).stream().filter(n->buttons.getInt(n+".slot")==slot).findFirst().orElse("");
            Material mat=Material.matchMaterial(buttons.getString(at+".icon","GRAY_STAINED_GLASS_PANE"));
            String title=at.isEmpty()?"·":buttons.getString(at+".title",at);
            if(english(p)&&!at.isEmpty())title=word(p,"button-"+at);
            String hint=selected!=null?word(p,"put"):word(p,"pick");
            Runnable move=()->{
                if(!admin(p))return;
                if(revision!=layoutRevision){layout(p,null);return;}
                if(selected==null){
                    if(at.isEmpty()){say(p,word(p,"pick"));return;}
                    layout(p,at);return;
                }
                String previous=gui.saveToString();
                if(!at.isEmpty())buttons.set(at+".slot",buttons.getInt(selected+".slot"));
                buttons.set(selected+".slot",slot);
                if(draft){
                    data.set(draftKey(p)+"yaml",editing.saveToString());save();audit(p,"draft "+selected+" -> "+slot);layout(p,null);return;
                }
                try{commitLayout(gui.saveToString());undo.push(previous);if(undo.size()>30)undo.removeLast();redo.clear();audit(p,"move "+selected+" -> "+slot);}
                catch(Exception e){try{gui.loadFromString(previous);}catch(Exception err){getLogger().severe(err.toString());}say(p,e.toString());return;}
                say(p,word(p,"saved")+" "+selected+" → "+slot);layout(p,null);
            };
            m.button(i,at.equals(selected)?Material.LIME_DYE:mat==null?Material.PAPER:mat,title,hint+" • "+slot,move);
            m.right.put(i,move);
        }
        show(p,m);
        say(p,selected==null?word(p,"pick"):word(p,"put"));
    }
    String usage(CommandSender sender,String cmd){
        boolean en=sender instanceof Player p&&english(p);
        if(cfg("guide")!=null&&cfg("guide").contains(cmd+".syntax"))return (en?"Usage":"Формат")+" §b/"+cfg("guide").getString(cmd+".syntax")+" §7• "+cfg("guide").getString(cmd+(en?".en":".ru"));
        String tail=switch(cmd){
            case "tempban","tempmute" -> en?"<player> <minutes> [reason]":"<игрок> <минуты> [причина]";
            case "warn","report","msg","mail" -> en?"<player> <text>":"<игрок> <текст>";
            case "eco" -> "give|take|set|reset <name> <N> [coins|tokens|crystals]";
            case "pay" -> "<name> <N> [coins|tokens|crystals]";
            case "staffchat","broadcast","r" -> en?"<message>":"<сообщение>";
            case "servergo" -> en?"<server>":"<сервер>";
            case "lang" -> "ru|en|auto";
            case "theme" -> String.join(" | ",THEMES.keySet());
            case "mregion" -> "pos1 | set <id> <owner> | remove <id>";
            case "kit" -> "[start] | create <id> | edit <id>";
            case "gamemode" -> "creative|survival|adventure|spectator";
            
            case "visit" -> "<player> <home>";
            default -> en?"<name>":"<имя>";
        };
        return (en?"Usage":"Формат")+" §b/"+cmd+" "+tail;
    }
    String local(Player p,String s){
        boolean en=english(p);
        var dict=cfg(en?"en":"ru");
        String direct=dict.getString("phrases."+s.replace(".","_"));
        if(direct!=null)return direct;
        if(s.contains(" / ")&&!s.startsWith("/")){
            String[] parts=s.split(" / ",2);
            if(parts[0].matches(".*[А-Яа-яЁё].*"))s=parts[en?1:0];
        }
        if(!en)s=s.replace(" chat / cancel"," чат, отмена — cancel").replace(" coins"," монет").replace(" tokens"," жетонов").replace(" crystals"," кристаллов")
            .replace(" days"," дн.").replace(" min samples"," по минутам").replace(" • chat / cancel"," • в чат, отмена — cancel")
            .replace("Maintenance ","Техработы ").replace("Vanish ","Невидимость ").replace("Spy ","Наблюдение ").replace("Freeze ","Заморозка ")
            .replace(" true"," включено").replace(" false"," выключено").replace(" ON"," включено").replace(" OFF"," выключено");
        else s=s.replace("Сохранено","Saved").replace("Удалено","Removed").replace("<название>","<name>");
        return s;
    }
    final Map<UUID,Panel> activeMenus=new HashMap<>();
    void show(Player p,Panel m){
        if(!m.editor&&!m.main&&!m.actions.containsKey(35)&&m.inventory.getItem(35)==null)m.button(35,Material.BARRIER,word(p,"button-close"),"",p::closeInventory);
        m.inventory=Labels.localize(m,m.inventory,m.heading,m.labels,english(p));hub.decorate(p,m);activeMenus.put(p.getUniqueId(),m);
        p.openInventory(m.inventory);
        
    }
    @EventHandler public void closed(InventoryCloseEvent e){
        var id=e.getPlayer().getUniqueId();
        var m=activeMenus.get(id);
        if(m!=null&&e.getInventory().equals(m.inventory))activeMenus.remove(id);
    }
    void relocateHome(Player p,String name){
        String path=root(p,true)+"."+name;
        var list=data.getDoubleList(path+".pos");
        World world=Bukkit.getWorld(UUID.fromString(data.getString(path+".world")));
        if(world==null||list.size()!=5){say(p,word(p,"unsafe"));return;}
        Location loc=new Location(world,list.get(0),list.get(1),list.get(2),list.get(3).floatValue(),list.get(4).floatValue());
        if(safe(loc)){travel(p,loc);return;}
        for(int r=0;r<=2;r++)for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++){
            if(Math.max(Math.abs(x),Math.abs(z))!=r)continue;
            for(int y:new int[]{0,1,-1,2,-2}){
                Location test=new Location(world,loc.getBlockX()+.5+x,loc.getBlockY()+y,loc.getBlockZ()+.5+z,loc.getYaw(),loc.getPitch());
                if(safe(test)){say(p,word(p,"near"));travel(p,test);return;}
            }
        }
        say(p,word(p,"unsafe"));
    }
    void decorate(ItemStack item,Player p,org.bukkit.configuration.ConfigurationSection c){
        var meta=item.getItemMeta();
        if(c.contains("model"))meta.setCustomModelData(c.getInt("model"));
        if(meta instanceof org.bukkit.inventory.meta.SkullMeta skull){
            String hash=c.getString("texture","");
            if(hash.matches("[a-f0-9]{64}"))try{
                var profile=Bukkit.createPlayerProfile(UUID.nameUUIDFromBytes(hash.getBytes()));
                var t=profile.getTextures();t.setSkin(java.net.URI.create("https://textures.minecraft.net/texture/"+hash).toURL());
                profile.setTextures(t);skull.setOwnerProfile(profile);
            }catch(Exception e){getLogger().warning(e.toString());}
            else skull.setOwningPlayer(p);
        }
        item.setItemMeta(meta);
    }
    void reveal(Player p,Panel m){
        var contents=m.inventory.getContents();m.inventory.clear();
        show(p,m);
        for(int col=0;col<9;col++){
            int x=col;
            Bukkit.getScheduler().runTaskLater(this,()->{
                if(activeMenus.get(p.getUniqueId())!=m)return;
                for(int i=x;i<36;i+=9)if(contents[i]!=null)m.inventory.setItem(i,contents[i]);
            },col);
        }
    }
    int seconds;
    void announce(){
        int interval=getConfig().getInt("announcement-seconds",300);
        var list=getConfig().getStringList("announcements");
        if(interval>0&&enabled("chat")&&!list.isEmpty()&&++seconds%interval==0)
            for(var p:Bukkit.getOnlinePlayers())rich(p,list.get((seconds/interval-1)%list.size()));
        if(!getConfig().getString("redis-uri","").isEmpty())sync();
    }
    void connect(Player p,String server)throws IOException{
        if(!getConfig().getStringList("velocity-servers").contains(server)||fighting(p)||frozen.contains(p.getUniqueId()))throw new IllegalArgumentException("Server unavailable");
        String uri=getConfig().getString("redis-uri","");
        if(uri.isEmpty()){switchServer(p,server);return;}
        UUID id=p.getUniqueId();
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{
            try(var redis=new redis.clients.jedis.Jedis(java.net.URI.create(uri))){
                redis.setex("mayak:arrival:"+server+":"+id,20,"spawn");
                Bukkit.getScheduler().runTask(this,()->{
                    if(p.isOnline()&&!fighting(p)&&!frozen.contains(id))try{switchServer(p,server);}catch(IOException e){say(p,"Transfer failed");}
                });
            }catch(Exception e){getLogger().warning("Redis transfer unavailable");}
        });
    }
    void arrival(Player p){
        String uri=getConfig().getString("redis-uri","");
        String ticket="mayak:arrival:"+getConfig().getString("server-id","lobby")+":"+p.getUniqueId();
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{
            try(var redis=new redis.clients.jedis.Jedis(java.net.URI.create(uri))){
                if("spawn".equals(redis.getDel(ticket)))Bukkit.getScheduler().runTask(this,()->{
                    if(p.isOnline())run(p,"spawn");
                });
            }catch(Exception e){getLogger().warning("Redis transfer lookup failed");}
        });
    }
    void switchServer(Player p,String server)throws IOException{
        var buf=new ByteArrayOutputStream();var out=new DataOutputStream(buf);
        out.writeUTF("Connect");out.writeUTF(server);p.sendPluginMessage(this,"BungeeCord",buf.toByteArray());
    }
    void checkUpdates(){
        String url=getConfig().getString("update-url","");
        if(!url.startsWith("https://"))return;
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{
            try{
                var conn=java.net.URI.create(url).toURL().openConnection();conn.setConnectTimeout(4000);conn.setReadTimeout(4000);
                try(var in=conn.getInputStream()){
                    String v=new String(in.readNBytes(64)).trim();
                    if(v.matches("[0-9]+[.][0-9]+[.][0-9]+")&&!v.equals(getDescription().getVersion()))getLogger().info("Available version: "+v);
                }
            }catch(Exception e){getLogger().warning("Update check failed");}
        });
    }


    volatile boolean syncing;
    volatile Map<String,String> presence=Map.of();
    void sync(){
        if(syncing)return;
        String uri=getConfig().getString("redis-uri"),local=getConfig().getString("server-id","lobby");
        var servers=getConfig().getStringList("velocity-servers");
        String names=String.join(",",Bukkit.getOnlinePlayers().stream().filter(p->!vanished.contains(p.getUniqueId())).map(Player::getName).toList());
        syncing=true;
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{
            try(var redis=new redis.clients.jedis.Jedis(java.net.URI.create(uri))){
                redis.setex("mayak:presence:"+local,8,names);
                Map<String,String> next=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for(String server:servers){
                    String raw=redis.get("mayak:presence:"+server);
                    if(raw!=null&&!raw.isEmpty())for(String name:raw.split(","))next.put(name,server);
                }
                presence=next;
            }catch(Exception e){presence=Map.of();getLogger().warning("Redis presence sync unavailable");}
            finally{syncing=false;}
        });
    }
    private String root(Player p, boolean home) {
        return home ? "homes." + p.getUniqueId() : "warps";
    }

    private List<String> names(Player p, boolean home) {
        var section = data.getConfigurationSection(root(p, home));
        return section == null ? List.of() : section.getKeys(false).stream().sorted().toList();
    }

    private void point(Player p, String cmd, String[] args) throws IOException {
        boolean home = cmd.endsWith("home");
        if (args.length > 1 || (!home && args.length == 0)) {
            say(p, "/" + cmd + " <название>");
            return;
        }
        String name = args.length == 0 ? tr(p,"дом","home") : args[0].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-zа-яё0-9_-]{1,20}")) {
            say(p, "Нужно 1–20 букв, цифр, дефисов или подчёркиваний.");
            return;
        }
        String key = root(p, home) + "." + name;
        if(!home&&(cmd.equals("setwarp")||cmd.equals("delwarp"))){
            boolean create=cmd.equals("setwarp");
            long cost=Math.max(0,getConfig().getLong("warp-price",50000));
            if(create==data.contains(key)){say(p,create?tr(p,"Имя занято","Name taken"):tr(p,"Варп не найден","Unknown warp"));return;}
            if(!create&&!admin(p)&&!p.getUniqueId().toString().equals(data.getString(key+".owner"))){say(p,tr(p,"Только владелец","Owner only"));return;}
            Location dest=p.getLocation();
            Panel menu=new Panel("/"+cmd+" "+name);
            menu.button(12,Material.LIME_CONCRETE,tr(p,"Подтвердить","Confirm"),create?cost+" • "+balance(p):tr(p,"Удалить без возврата","Delete without refund"),()->{
                p.closeInventory();
                if(!p.hasPermission("mayak.use")||create==data.contains(key)||!enabled(module(cmd)))throw new IllegalArgumentException(tr(p,"Условия изменились","Conditions changed"));
                if(create){
                    if(cost>0){if(total(p,"coins")<cost)throw new IllegalArgumentException(tr(p,"Нужно ","Required ")+cost);adjust(p,"coins",-cost,"warp "+name);}
                    data.set(key+".world",dest.getWorld().getUID().toString());
                    data.set(key+".pos",List.of(dest.getX(),dest.getY(),dest.getZ(),(double)dest.getYaw(),(double)dest.getPitch()));
                    data.set(key+".owner",p.getUniqueId().toString());
                }else if(admin(p)||p.getUniqueId().toString().equals(data.getString(key+".owner")))data.set(key,null);
                else throw new IllegalArgumentException("Owner only");
                save();say(p,"✓ /"+cmd+" "+name);
            });
            menu.button(14,Material.RED_CONCRETE,tr(p,"Отмена","Cancel"),name,p::closeInventory);show(p,menu);return;
        }
        if(cmd.equals("home")&&data.contains(key)){relocateHome(p,name);return;}
        if(cmd.equals("sethome")&&args.length==0&&data.contains(key)){
            say(p,word(p,"exists"));open(p,"homes",0);return;
        }
        if (cmd.startsWith("set")) {
            if (home && !data.contains(key) && names(p,true).size() >= limit(p)) {
                say(p, "Достигнут лимит домов.");
                return;
            }
            Location l = p.getLocation();
            data.set(key + ".world", l.getWorld().getUID().toString());
            data.set(key + ".pos", List.of(l.getX(), l.getY(), l.getZ(), (double)l.getYaw(), (double)l.getPitch()));
            save();
            say(p, "Сохранено §b" + name);
        } else if (!data.contains(key)) {
            say(p, "Точка не найдена.");if(cmd.equals("home"))open(p,"homes",0);
        } else if (cmd.startsWith("del")) {
            data.set(key, null);
            save();
            say(p, "Удалено §b" + name);
        } else {
            World w = Bukkit.getWorld(UUID.fromString(data.getString(key + ".world")));
            var v = data.getDoubleList(key + ".pos");
            if (w == null || v.size() != 5) { say(p, "Точка недоступна."); return; }
            Location l = new Location(w,v.get(0),v.get(1),v.get(2),v.get(3).floatValue(),v.get(4).floatValue());
            if (!l.getBlock().isPassable() || !l.clone().add(0,1,0).getBlock().isPassable()) {
                say(p, "Точка заблокирована.");
                return;
            }
            travel(p,l);
        }
    }


    record Request(UUID from,long expires,boolean here){}
    final Map<UUID,org.bukkit.boss.BossBar> bars=new HashMap<>();
    final Map<UUID,java.util.function.Consumer<String>> input=new java.util.concurrent.ConcurrentHashMap<>();
    void ask(Player p,String prompt,java.util.function.Consumer<String> action){
        p.closeInventory();input.put(p.getUniqueId(),action);Bukkit.getScheduler().runTaskLater(this,()->{if(input.remove(p.getUniqueId(),action))say(p,tr(p,"Время ввода истекло","Input expired"));},1200);say(p,prompt+" • chat / cancel");
    }
    void editHome(Player p,String name){
        String k=root(p,true)+"."+name;
        Panel m=new Panel(name);
        m.button(10,Material.NAME_TAG,word(p,"rename"),word(p,"newName"),()->ask(p,word(p,"newName"),v->{
            String to=root(p,true)+"."+slug(v.toLowerCase(Locale.ROOT));
            if(!data.contains(k)||data.contains(to))throw new IllegalArgumentException("Invalid home");
            var fields=data.getConfigurationSection(k);
            for(String field:fields.getKeys(false)) data.set(to+"."+field,fields.get(field));
            data.set(k,null);save();open(p,"homes",0);
        }));
        m.button(12,Material.PAPER,word(p,"desc"),word(p,"desc"),()->ask(p,word(p,"desc"),v->{
            if(data.contains(k))data.set(k+".desc",v.substring(0,Math.min(v.length(),60)));save();open(p,"homes",0);
        }));
        m.button(14,Material.ITEM_FRAME,word(p,"icon"),word(p,"hold"),()->{
            var mat=p.getInventory().getItemInMainHand().getType();
            if(mat.isAir())throw new IllegalArgumentException(word(p,"hold"));data.set(k+".icon",mat.name());save();open(p,"homes",0);
        });
        m.button(16,Material.OAK_SIGN,word(p,"publicHome")+" "+word(p,data.getBoolean(k+".public")?"active":"inactive"),"/visit "+p.getName()+" "+name,()->{
            data.set(k+".public",!data.getBoolean(k+".public"));save();editHome(p,name);
        });
        show(p,m);
    }
    void request(Player p,String c,String[] a){
        UUID id=p.getUniqueId();
        switch(c){
            case "visit" -> {
                Player q=online(arg(a,0));String k=root(q,true)+"."+slug(arg(a,1));
                if(!data.getBoolean(k+".public")&&data.getLong(k+".guest"+id)<now())throw new IllegalArgumentException("Private");
                var v=data.getDoubleList(k+".pos");var w=Bukkit.getWorld(UUID.fromString(data.getString(k+".world")));
                if(w!=null)travel(p,new Location(w,v.get(0),v.get(1),v.get(2)));
            }
            case "tptoggle" -> {if(toggle(p,"blockTp"))requests.remove(id);}
            case "tpauto" -> toggle(p,"autoFriends");
            case "tpcancel" -> {requests.values().removeIf(r->r.from.equals(id));say(p,"OK");}
            case "tpaccept","tpdeny" -> {
                var r=requests.remove(id);
                if(r==null||r.expires<now()||(a.length>0&&!r.from.toString().equals(a[0])))throw new IllegalArgumentException("Expired");
                Player q=Bukkit.getPlayer(r.from);
                if(q!=null){
                    if(c.equals("tpdeny"))say(q,"Отклонено / Denied");
                    else if(r.here)travel(p,q.getLocation());else travel(q,p.getLocation());
                }
            }
            default -> {
                Player q=online(arg(a,0));
                if(q.equals(p)||!p.canSee(q)||flag(q,"blockTp"))throw new IllegalArgumentException("Unavailable");
                var old=requests.get(q.getUniqueId());
                if(old!=null&&old.expires>now())throw new IllegalArgumentException("Busy");
                boolean here=c.equals("tpahere");
                if(flag(q,"autoFriends")&&flag(q,"friends."+id)){if(here)travel(q,p.getLocation());else travel(p,q.getLocation());return;}
                requests.put(q.getUniqueId(),new Request(id,now()+1000L*getConfig().getInt("request-seconds",60),here));
                say(q,p.getName()+ (here?tr(q," зовёт к себе"," invites you"):tr(q," хочет к вам"," wants to visit")));
                rich(q,"<green><click:run_command:'/mayak:tpaccept "+id+"'>["+tr(q,"Принять","Accept")+"]</click> <red><click:run_command:'/mayak:tpdeny "+id+"'>["+tr(q,"Отклонить","Deny")+"]</click>");
                say(p,"OK");
            }
        }
    }
    boolean fighting(Player p){
        if(!installed("CombatLogX"))return false;
        try{
            Object x=Bukkit.getPluginManager().getPlugin("CombatLogX");
            Object mgr=x.getClass().getMethod("getCombatManager").invoke(x);
            return (boolean)mgr.getClass().getMethod("isInCombat",Player.class).invoke(mgr,p);
        }catch(Exception e){getLogger().warning("CombatLogX API unavailable: "+e);return true;}
    }
    boolean safe(Location l){
        World w=l.getWorld();
        if(l.getY()<w.getMinHeight()+1||l.getY()+1.8>=w.getMaxHeight()||!w.getWorldBorder().isInside(l))return false;
        for(double x:new double[]{-.3,.3})for(double z:new double[]{-.3,.3}){
            var foot=l.clone().add(x,0,z);
            var floor=foot.clone().subtract(0,.01,0).getBlock();
            if(!floor.getType().isSolid()||floor.isPassable())return false;
            for(double y:new double[]{-.01,0,.9,1.79}){
                var b=foot.clone().add(0,y,0).getBlock();
                if((y>=0&&!b.isPassable())||b.isLiquid()||b.getType().name().matches(".*(LAVA|FIRE|MAGMA|CACTUS|BERRY|POWDER_SNOW|PORTAL|DRIPSTONE|WITHER_ROSE|COBWEB).*"))return false;
            }
        }return true;
    }
    void cancel(Player p){
        var t=pending.remove(p.getUniqueId());if(t!=null)t.cancel();
        var bar=bars.remove(p.getUniqueId());if(bar!=null)bar.removeAll();
    }
    @EventHandler(ignoreCancelled=true) public void move(PlayerMoveEvent e){
        Player p=e.getPlayer();
        if(e.getTo()==null||e.getFrom().toVector().equals(e.getTo().toVector()))return;
        if(frozen.contains(p.getUniqueId())){e.setCancelled(true);return;}
        awake(p);active.add(p.getUniqueId());
        if(pending.containsKey(p.getUniqueId())){cancel(p);say(p,tr(p,"Телепортация отменена","Teleport cancelled"));}
    }
    @EventHandler public void external(org.bukkit.event.player.PlayerTeleportEvent e){
        if(frozen.contains(e.getPlayer().getUniqueId()))e.setCancelled(true);
        cancel(e.getPlayer());
    }
    @EventHandler public void died(org.bukkit.event.entity.PlayerDeathEvent e){cancel(e.getEntity());}
    void travel(Player p,Location dest){travel(p,dest,()->true);}
    void travel(Player p, Location dest,java.util.function.BooleanSupplier valid){
        cancel(p);
        if(fighting(p)||frozen.contains(p.getUniqueId())){say(p,"Teleport blocked");return;}
        int delay=Math.clamp(getConfig().getInt("delay",3),0,3600);
        var bar=Bukkit.createBossBar(tr(p,"Не двигайтесь","Stand still"),org.bukkit.boss.BarColor.BLUE,org.bukkit.boss.BarStyle.SOLID);
        bars.put(p.getUniqueId(),bar);bar.addPlayer(p);
        long[] ticks={delay*20L};
        pending.put(p.getUniqueId(),Bukkit.getScheduler().runTaskTimer(this,()->{
            if(ticks[0]>0){
                bar.setProgress(ticks[0]/(20.0*delay));ticks[0]-=4;
                p.spawnParticle(Particle.END_ROD,p.getLocation(),5,.45,.5,.45,.02);return;
            }
            cancel(p);
            Location start=p.getLocation();
            if(!valid.getAsBoolean()||frozen.contains(p.getUniqueId())||fighting(p)||!dest.isWorldLoaded()||!safe(dest)||!p.teleport(dest)){say(p,tr(p,"Точка недоступна","Unsafe destination"));return;}
            back.put(p.getUniqueId(),start);sound(p,"teleport");
            p.spawnParticle(Particle.PORTAL,p.getLocation(),50,.5,1,.5,.2);
        },0,4));
    }

    public List<String> onTabComplete(CommandSender sender, Command c, String label, String[] args) {
        if (!(sender instanceof Player p)||args.length==0)return List.of();
        String key=args[args.length-1].toLowerCase(Locale.ROOT);
        if(args.length==1&&c.getName().equals("help"))return guides(p).stream().filter(n->n.startsWith(key)).toList();
        if(args.length==3&&c.getName().equals("region")&&Set.of("invite","invate").contains(args[0]))return claims.ids(p).stream().filter(n->n.startsWith(key)).toList();
        if(args.length==2&&c.getName().equals("clan")&&Set.of("invite","kick").contains(args[0])||
            args.length==2&&c.getName().equals("gamemode")||args.length==1&&Set.of("gmc","gms","gmsp","gma").contains(c.getName())||
            args.length==2&&c.getName().equals("region")&&Set.of("invite","invate","remove","kick","give").contains(args[0])||
            args.length==2&&Set.of("eco","friends","party").contains(c.getName())||
            args.length==1&&Set.of("profile","msg","report","ignore","tpa","tpahere","tphere","pay","bal","kick","ban","mute","tempban","tempmute","warn","history","freeze","invsee","ecsee","sudo","visit","mail","unmute","ext","clear").contains(c.getName()))
            return Bukkit.getOnlinePlayers().stream().filter(p::canSee).map(Player::getName).filter(n->n.toLowerCase(Locale.ROOT).startsWith(key)).sorted().toList();
        if(args.length!=1)return List.of();
        String cmd = c.getName();
        return switch(cmd) {
            case "gamemode" -> List.of("0","1","2","3","survival","creative","adventure","spectator").stream().filter(n->n.startsWith(key)).toList();
            case "clan" -> List.of("top","create","invite","accept","info","home","sethome","bank","roles","allies","chat","kick","leave","disband").stream().filter(n->n.startsWith(key)).toList();
            case "channel" -> admin(p)?List.of("local","global","staff"):List.of("local","global");
            case "region" -> List.of("market","menu","invite","invate","remove","border","info","buy","list","delete","give").stream().filter(n->n.startsWith(key)&&(!n.equals("give")||admin(p))).toList();
            case "mayak" -> List.of("admin","edit","reload","debug","draft","preview","publish","discard","undo","redo","help","version");
            case "eco" -> List.of("give","take","set","reset");
            case "kit" -> java.util.stream.Stream.concat(getConfig().getConfigurationSection("kits").getKeys(false).stream(),admin(p)?java.util.stream.Stream.of("create","edit"):java.util.stream.Stream.empty()).filter(v->v.startsWith(args[0])).toList();
            case "lang" -> List.of("en","ru","auto").stream().filter(n->n.startsWith(args[0])).toList();
            case "home","delhome","warp","delwarp" -> names(p,cmd.endsWith("home")).stream()
                .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
            
            default -> List.of();
        };
    }

    
    private void extra(Player p,String cmd,String[] args)throws IOException{
        UUID id=p.getUniqueId();
        switch(cmd){
            case "back" -> {
                if(back.containsKey(id)) travel(p,back.get(id)); else say(p,"Нет предыдущей точки.");
            }
            case "setspawn" -> {
                var l=p.getLocation();
                data.set("spawn.world",l.getWorld().getUID().toString());
                data.set("spawn.pos",List.of(l.getX(),l.getY(),l.getZ(),(double)l.getYaw(),(double)l.getPitch()));
                save();say(p,"Спавн сохранён.");
            }
            case "spawn" -> {
                if(!data.contains("spawn")) {travel(p,p.getWorld().getSpawnLocation());return;}
                World w=Bukkit.getWorld(UUID.fromString(data.getString("spawn.world")));
                var v=data.getDoubleList("spawn.pos");
                if(w==null){say(p,"Мир недоступен.");return;}
                travel(p,new Location(w,v.get(0),v.get(1),v.get(2),v.get(3).floatValue(),v.get(4).floatValue()));
            }
            case "rtp" -> {
                World w=p.getWorld();
                if(w.getEnvironment()!=World.Environment.NORMAL){say(p,"Только в обычном мире.");return;}
                int r=Math.clamp(getConfig().getInt("radius",1000),16,100000);
                var random=java.util.concurrent.ThreadLocalRandom.current();
                for(int i=0;i<8;i++){
                    var l=w.getSpawnLocation().add(random.nextInt(-r,r+1),0,random.nextInt(-r,r+1));
                    if(!w.getWorldBorder().isInside(l))continue;
                    var ground=w.getHighestBlockAt(l,HeightMap.MOTION_BLOCKING_NO_LEAVES);
                    var to=ground.getLocation().add(.5,1,.5);
                    if(!safe(to)||!ground.getType().isSolid() || Set.of(Material.CACTUS,Material.MAGMA_BLOCK,Material.CAMPFIRE,Material.SOUL_CAMPFIRE).contains(ground.getType())
                        || !to.getBlock().getType().isAir() || !to.clone().add(0,1,0).getBlock().getType().isAir())continue;
                    travel(p,to);return;
                }
                say(p,"Не удалось подобрать место.");
            }
        }
    }
    private void sound(Player p,String key){
        String s=gui.getString("sounds."+key,"");
        if(!s.isBlank())p.playSound(p.getLocation(),s,.6f,1f);
    }
    private int frame;
    private void animate(){
        frame++;
        var colors=gui.getStringList("frames");
        if(colors.isEmpty())return;
        for(Player p:Bukkit.getOnlinePlayers()){
            Panel m=activeMenus.get(p.getUniqueId());if(m==null||!m.main)continue;
            for(String b:gui.getConfigurationSection("buttons").getKeys(false)){
                var c=gui.getConfigurationSection("buttons."+b);
                var icons=c.getStringList("icons");int slot=c.getInt("slot");
                if(!icons.isEmpty()&&slot>=0&&slot<36&&m.inventory.getItem(slot)!=null){
                    Material type=Material.matchMaterial(icons.get(Math.floorMod(frame,icons.size())));
                    if(type!=null)m.inventory.getItem(slot).setType(type);
                }
            }
            for(int i=0;i<9;i++){
                Material mat=(frame+i)%4==0?THEMES.getOrDefault(data.getString(key(p)+"theme","sea"),Material.CYAN_STAINED_GLASS_PANE):Material.matchMaterial(colors.get(Math.floorMod(frame+i,colors.size())));
                if(mat!=null&&!m.actions.containsKey(i))m.inventory.setItem(i,new ItemStack(mat));
            }
        }
    }

    static final class Panel implements InventoryHolder { boolean editor;
        String design;final Set<Integer> fixed=new HashSet<>();final Map<Integer,Integer> original=new HashMap<>();
        void design(String id,Integer... slots){design=id;fixed.addAll(List.of(slots));}
        boolean main, busy;
        Inventory inventory; final String heading; final Set<Integer> labels=new HashSet<>();
        final Map<Integer,Runnable> right=new HashMap<>();
        final Map<Integer,Runnable> actions = new HashMap<>();
        Panel(String title){this(title,36);}
        Panel(String title,int size) { heading=InterfaceSkin.title+title; inventory = Bukkit.createInventory(this,size,heading); }
        public Inventory getInventory() { return inventory; }
        void button(int slot, Material material, String name, String help, Runnable action) {
            ItemStack item = new ItemStack(material);
            var meta = item.getItemMeta();
            labels.add(slot);meta.setDisplayName(InterfaceSkin.button+name);
            meta.setLore(InterfaceSkin.wrap(Arrays.asList(help.split("[|]"))));
            item.setItemMeta(meta);
            inventory.setItem(slot,item);
            actions.put(slot,action);
        }
    }

    void run(Player p,String cmd,String... args) {
        p.closeInventory();
        getCommand(cmd).execute(p,cmd,args);
    }

    void open(Player p,String view,int page) {
        if (!p.hasPermission("mayak.use")) return;
        sound(p,"open");
        if (view.equals("menu")) {
            Panel m = new Panel(tr(p,gui.getString("title","Навигация"),"Navigation"));
            m.main=true;m.design("main",0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35);
            var buttons=gui.getConfigurationSection("buttons");
            for(String key:buttons.getKeys(false)){
                var c=buttons.getConfigurationSection(key);
                int slot=c.getInt("slot");
                Material icon=Material.matchMaterial(c.getString("icon","PAPER"));
                if(icon==null||slot<0||slot>=36)continue;
                Runnable action=switch(key){
                    case "homes","warps","players" -> ()->open(p,key,0);
                    case "profile" -> ()->community.profile(p,p.getUniqueId());
                    case "kit" -> ()->run(p,"kit",getConfig().getString("starter","start"));
                    case "notifications","orders","sell","settings","top","ah","shop","events","clan","help","spawn","back","rtp","pay","kits","daily","transactions","graph" -> ()->run(p,key);
                    default -> p::closeInventory;
                };
                String title=c.getString("title",key);
                if(title.contains("{balance}"))title=title.replace("{balance}",balance(p));
                String stats="HP "+(int)p.getHealth()+" • "+(p.getStatistic(Statistic.PLAY_ONE_MINUTE)/1200)+" min • "+balance(p)+" coins";
                m.button(slot,icon,tr(p,title.replace("{player}",p.getName()),key.equals("profile")?p.getName():word(p,"button-"+key).replace("{balance}",balance(p))),
                    tr(p,c.getString("hint","").replace("{stats}",stats),key.equals("profile")?stats:word(p,"hint-"+key)),action);
                decorate(m.inventory.getItem(slot),p,c);
                if(key.equals("profile"))profile(p,m,slot);
            }
            if(enabled("claims")&&!m.actions.containsKey(33))m.button(33,Material.IRON_BLOCK,word(p,"plot"),word(p,"plotHelp"),()->run(p,"region"));
            if(admin(p)&&!m.actions.containsKey(35))m.button(35,Material.COMPARATOR,word(p,"admin"),word(p,"manage"),()->run(p,"admin"));
            reveal(p,m);
            return;
        }
        boolean home = view.equals("homes"), players = view.equals("players");
        List<String> list = players ? Bukkit.getOnlinePlayers().stream()
            .filter(q->!q.equals(p) && p.canSee(q)).map(Player::getName).sorted().toList() : names(p,home);
        Panel m = new Panel(tr(p,gui.getString(view,view),word(p,"button-"+view))+" • "+(page+1));
        for(int i=page*27;i<Math.min(list.size(),page*27+27);i++) {
            String name = list.get(i);
            String path=root(p,true)+"."+name;
            if(home)m.right.put(i%27,()->editHome(p,name));
            m.button(i%27,home?Material.valueOf(data.getString(path+".icon","OAK_DOOR")):players?Material.PLAYER_HEAD:Material.ENDER_EYE,
                name,home?data.getString(path+".desc","")+" • "+word(p,"edit"):players?word(p,"request"):word(p,"travel"),
                ()->run(p,home?"home":players?"tpa":"warp",name));
        }
        if(list.isEmpty()) m.button(13,home?Material.CYAN_BED:Material.PAPER,word(p,home?"newHome":"empty"),home?word(p,"here"):word(p,"return"),()->{if(home)run(p,"sethome");else open(p,"menu",0);});
        if(page>0) m.button(27,Material.ARROW,word(p,"prev"),word(p,"prev"),()->open(p,view,page-1));
        if(home)m.button(29,Material.LIME_DYE,word(p,"newHome"),word(p,"here"),()->{
            if(list.isEmpty())run(p,"sethome");else ask(p,word(p,"newName"),name->run(p,"sethome",slug(name)));
        });
        m.button(31,Material.NETHER_STAR,word(p,"navigation"),word(p,"return"),()->open(p,"menu",0));
        if(list.size()>(page+1)*27) m.button(35,Material.ARROW,word(p,"next"),word(p,"next"),()->open(p,view,page+1));
        show(p,m);
    }

    @EventHandler public void click(InventoryClickEvent e){
        Panel m=activeMenus.get(e.getWhoClicked().getUniqueId());
        if(m==null||!e.getView().getTopInventory().equals(m.inventory))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||e.getCurrentItem()==null)return;
        if(e.getClick()==ClickType.SHIFT_RIGHT&&hub.editing.remove(p.getUniqueId())&&admin(p)){int slot=e.getRawSlot();runAction(p,m,()->hub.buttonEditor(p,m,slot));return;}
        switch(e.getClick()){
            case LEFT,SHIFT_LEFT -> runAction(p,m,m.actions.get(e.getRawSlot()));
            case RIGHT,SHIFT_RIGHT -> runAction(p,m,m.right.getOrDefault(e.getRawSlot(),m.actions.get(e.getRawSlot())));
            default -> {}
        }
    }
    final Map<UUID,Long> clickTimes=new HashMap<>();
    void runAction(Player p,Panel m,Runnable action){
        UUID id=p.getUniqueId();
        if(action==null||m.busy||clickTimes.getOrDefault(id,0L)>now())return;
        clickTimes.put(id,now()+getConfig().getLong("click-delay-ms",150));
        m.busy=true;
        Bukkit.getScheduler().runTask(this,()->{
            m.busy=false;
            if(!p.isOnline()||activeMenus.get(id)!=m||!m.inventory.equals(p.getOpenInventory().getTopInventory())||m.editor&&!admin(p))return;
            sound(p,"click");guard(p,action);
        });
    }
    @EventHandler public void drag(InventoryDragEvent e){
        Panel m=activeMenus.get(e.getWhoClicked().getUniqueId());
        if(m==null||!m.inventory.equals(e.getView().getTopInventory()))return;
        e.setCancelled(true);
        if(m.editor&&e.getRawSlots().size()==1&&e.getWhoClicked() instanceof Player p&&admin(p))
            runAction(p,m,m.actions.get(e.getRawSlots().iterator().next()));
    }
    final Set<UUID> staffMode=java.util.concurrent.ConcurrentHashMap.newKeySet();
    void staffMessage(Player p,String message){
        UUID id=p.getUniqueId();
        if(!admin(p)){staffMode.remove(id);return;}
        if(message.isBlank()||message.equalsIgnoreCase("toggle")){
            if(!staffMode.add(id))staffMode.remove(id);
            say(p,"Staff • "+(staffMode.contains(id)?tr(p,"включён","on"):tr(p,"выключен","off")));return;
        }
        String line=format(p,getConfig().getString("staff-format","&8[&cSTAFF&8] {tag}&f{name} &8› &e"),zone(p))+ChatColor.stripColor(message);
        for(Player q:Bukkit.getOnlinePlayers())if(admin(q))q.sendMessage(line);
        getLogger().info(ChatColor.stripColor(line));
    }
    String maintenanceText(){return color(getConfig().getString("maintenance-text","&6Сервер на техобслуживании • Maintenance"));}
    @EventHandler public void ping(org.bukkit.event.server.ServerListPingEvent e){if(data.getBoolean("maintenance"))e.setMotd(maintenanceText());}
    void quiet(World world){if(getConfig().getBoolean("quiet-advancements",true))world.setGameRule(GameRule.ANNOUNCE_ADVANCEMENTS,false);}
    @EventHandler public void worldLoaded(org.bukkit.event.world.WorldLoadEvent e){quiet(e.getWorld());}
    boolean allowed(Player p,String raw){
        if(admin(p)||p.hasPermission("mayak.unfiltered")||!getConfig().getBoolean("filter-commands",true))return true;
        String n=raw.toLowerCase(Locale.ROOT);
        if(Set.of("ah","shop","clan").contains(n)&&!p.hasPermission("mayak.feature."+n))return false;
        if(n.equals("mayak:tpaccept")||n.equals("mayak:tpdeny"))return true;
        if(Set.of("ak","antikiller").contains(n))return Bukkit.getPluginManager().isPluginEnabled("AntiKiller")&&(p.hasPermission("antikiller.staff")||p.hasPermission("antikiller.reload"));if(Set.of("ni","nexitems").contains(n))return Bukkit.getPluginManager().isPluginEnabled("NexItems")&&p.hasPermission("nexitems.catalog"); if(n.contains(":"))return false;
        if(n.equals("prefix")&&p.hasPermission("j2k.admin"))return true;
        if(n.equals("titles")||n.equals("donate")&&donateEnabled()||n.equals("j2k")||getConfig().getStringList("extra-commands").contains(n))return true;
        var cmd=getCommand(getConfig().getString("aliases."+n,n));
        return cmd!=null&&cmd.testPermissionSilent(p);
    }
    @EventHandler(priority=org.bukkit.event.EventPriority.HIGHEST)
    public void tree(org.bukkit.event.player.PlayerCommandSendEvent e){
        Player p=e.getPlayer();
        if(!admin(p)&&!p.hasPermission("mayak.unfiltered")&&getConfig().getBoolean("filter-commands",true))
            e.getCommands().removeIf(n->!allowed(p,n)||!n.equals("ni")&&!n.equals("ak")&&!getConfig().getStringList("visible-commands").contains(n)&&!(Set.of("prefix","j2k").contains(n)&&p.hasPermission("j2k.admin")));
    }
    @Override public void onDisable(){
        if(cfg("rift")!=null)hub.discord("status","Сервер останавливается");
        for(Player p:Bukkit.getOnlinePlayers())try{
            community.restore(p);if(activeMenus.containsKey(p.getUniqueId()))p.closeInventory();
            release(p);p.setPlayerListName(null);p.setPlayerListHeaderFooter("","");
        }catch(Exception e){getLogger().log(java.util.logging.Level.SEVERE,p.getName(),e);}
        activeMenus.clear();bars.values().forEach(b->b.removeAll());bars.clear();
        if(failure!=null)dirty=true;
        flush();writer.shutdown();
        try{if(!writer.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS)){getLogger().severe("SQL timeout");writer.shutdownNow();}}
        catch(InterruptedException e){writer.shutdownNow();Thread.currentThread().interrupt();}
        try{if(db!=null)db.close();}catch(SQLException e){getLogger().log(java.util.logging.Level.SEVERE,"SQL close",e);}
    }
}






