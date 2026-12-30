package dev.mayak;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.hanging.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

final class Claims implements Listener {
    private final Mayak plugin;
    private final NamespacedKey mark;
    private final File file;
    private final Map<String,Plot> plots=new LinkedHashMap<>();
    private final Map<String,List<Plot>> chunks=new HashMap<>();
    private final Map<UUID,String> removals=new HashMap<>();
    private final Map<UUID,Long> deadlines=new HashMap<>();
    private final Map<UUID,Long> notices=new HashMap<>();
    private YamlConfiguration settings;

    record Plot(String id, UUID world,int x,int y,int z,int radius,UUID owner,String name,String type,Material block,Set<UUID> members){
        boolean inside(int u,int v){return Math.abs((long)x-u)<=radius&&Math.abs((long)z-v)<=radius;}
        boolean core(Block b){return b.getX()==x&&b.getY()==y&&b.getZ()==z;}
        boolean allowed(Player p){return p!=null&&(p.getUniqueId().equals(owner)||members.contains(p.getUniqueId())||p.hasPermission("mayak.claim.bypass"));}
        boolean owns(Player p){return owner.equals(p.getUniqueId())||p.hasPermission("mayak.admin");}
        String size(){int d=radius*2+1;return d+"×"+d;}
    }
    record Offer(UUID owner,UUID target,long price,int days,String code){}
    record Lease(UUID tenant,long end){}
    final Map<String,Offer> offers=new HashMap<>();
    final Map<String,Lease> leases=new HashMap<>();
    boolean leased(Plot t){var v=leases.get(t.id);return v!=null&&v.end>plugin.now();}
    String where(Plot t){var w=Bukkit.getWorld(t.world);return (w==null?"?":w.getName())+" • "+t.size()+" • "+t.x+" "+t.y+" "+t.z+" • "+t.id;}
    void check(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
    List<String> ids(Player p){return plots.values().stream().filter(t->t.owner.equals(p.getUniqueId())&&clan(t).isEmpty()).map(Plot::id).toList();}
    void invite(Player p,String nick,String selected){
        var who=plugin.known(nick);var t=selected.equalsIgnoreCase("list")?null:selected.isBlank()?at(p.getLocation()):plots.get(selected);
        if(t!=null&&t.owner.equals(p.getUniqueId())&&clan(t).isEmpty()){
            check(!who.equals(t.owner)&&p.hasPermission("mayak.claim"),"Нужен другой игрок");
            if(t.members.add(who)&&!store()){t.members.remove(who);throw new IllegalArgumentException("Ошибка сохранения");}
            plugin.hub.notice(who,"Регион • "+p.getName()+" предоставил доступ "+where(t));
            plugin.say(p,"✓ "+nick+" • "+where(t));return;
        }
        check(selected.isEmpty()||selected.equalsIgnoreCase("list"),"Регион недоступен");var m=new Mayak.Panel("Добавить "+nick,54);int slot=0;
        for(var area:plots.values())if(area.owner.equals(p.getUniqueId())&&clan(area).isEmpty()&&slot<53)
            m.button(slot++,Material.MAP,where(area),"Предоставить доступ к строительству",()->{invite(p,nick,area.id);p.closeInventory();});
        check(slot>0,"Нет личных регионов");plugin.show(p,m);
    }
    void offer(Player p,Plot t,UUID to,long price,int days){
        check(plots.get(t.id)==t&&t.owner.equals(p.getUniqueId())&&clan(t).isEmpty()&&!leased(t)&&!t.owner.equals(to),"Недоступно");
        if(to!=null)check(Bukkit.getPlayer(to)!=null,"Игрок не в сети");
        Offer next=new Offer(t.owner,to,price,days,UUID.randomUUID().toString());
        var m=new Mayak.Panel("Подтверждение");
        m.button(12,Material.EMERALD,to!=null?"Передать • "+plugin.community.name(to):days==0?"Выставить на продажу":"Сдать на "+days+" дн.",where(t)+" | "+price+" монет • за весь срок",()->{
            check(valid(p,t)&&t.owner.equals(p.getUniqueId())&&!leased(t),"Условия изменились");
            var old=offers.put(t.id,next);if(!store()){if(old==null)offers.remove(t.id);else offers.put(t.id,old);throw new IllegalArgumentException("Ошибка записи");}
            if(to!=null)plugin.hub.notice(to,"Передача региона • /region market • "+where(t));plugin.audit(p,"region offer "+next);manage(p,t);
        });
        m.button(14,Material.RED_DYE,"Назад","",()->manage(p,t));plugin.show(p,m);
    }
    void land(Player p,int page){
        var m=new Mayak.Panel("Биржа регионов");var list=plots.values().stream().filter(t->{var o=offers.get(t.id);return o!=null&&(o.target==null||o.target.equals(p.getUniqueId())||o.owner.equals(p.getUniqueId()));}).toList();
        for(int i=page*27;i<Math.min(list.size(),page*27+27);i++){
            Plot t=list.get(i);Offer o=offers.get(t.id);boolean mine=t.owner.equals(p.getUniqueId());
            m.button(i%27,Material.MAP,where(t),name(t)+" | "+(o.target!=null?"Передача":o.days==0?"Продажа":"Аренда • "+o.days+" дней")+" • "+o.price+" монет | "+(mine?"Снять объявление":"Условия и подтверждение"),()->{
                check(offers.get(t.id)==o&&plots.get(t.id)==t,"Обновите список");
                if(mine){offers.remove(t.id);if(!store())offers.put(t.id,o);land(p,0);return;}
                var ask=new Mayak.Panel("Подтверждение");
                ask.button(12,Material.EMERALD,"Принять • "+o.price,where(t)+" | "+(o.days>0?"Доступ на "+o.days+" дн. • владелец сохраняет права":"Вы станете владельцем • гости сброшены"),()->accept(p,t,o));
                ask.button(14,Material.RED_DYE,"Отмена","",()->land(p,page));plugin.show(p,ask);
            });
        }
        if(page>0)m.button(27,Material.ARROW,"←","",()->land(p,page-1));
        if((page+1)*27<list.size())m.button(35,Material.ARROW,"→","",()->land(p,page+1));
        m.button(29,Material.GOLD_INGOT,"Забрать выручку • "+plugin.data.getLong("proceeds."+p.getUniqueId()),"Общий счёт рынка и регионов",()->{String wallet="proceeds."+p.getUniqueId();long amount=plugin.data.getLong(wallet);check(amount>0&&plugin.enabled("economy"),"Нет доступной выручки");plugin.adjust(p,"coins",amount,"Выручка");plugin.data.set(wallet,null);plugin.save();land(p,page);});
        m.button(31,Material.ARROW,"К регионам","",()->menu(p));plugin.show(p,m);
    }
    void accept(Player p,Plot t,Offer o){
        UUID buyer=p.getUniqueId();check(plots.get(t.id)==t&&offers.get(t.id)==o&&o.owner.equals(t.owner)&&!leased(t)&&!buyer.equals(t.owner)&&p.hasPermission("mayak.claim")&&(o.target==null||buyer.equals(o.target)),"Условия изменились");
        check(o.days>0||count(p)<limit(p),"Недостаточно свободных регионов");
        check(o.price==0||plugin.enabled("economy"),"Экономика выключена");
        World w=Bukkit.getWorld(t.world);check(w!=null&&w.getBlockAt(t.x,t.y,t.z).getType()==t.block,"Блок не найден");
        String wallet="proceeds."+t.owner;long balance=Math.addExact(plugin.data.getLong(wallet),o.price);check(balance<=9007199254740991L,"Переполнение баланса");
        if(o.price>0)plugin.adjust(p,"coins",-o.price,"Регион "+t.id);
        offers.remove(t.id);
        if(o.days>0)leases.put(t.id,new Lease(buyer,plugin.now()+o.days*86400000L));
        else plots.put(t.id,new Plot(t.id,t.world,t.x,t.y,t.z,t.radius,buyer,p.getName(),t.type,t.block,new HashSet<>()));
        if(!store()){
            leases.remove(t.id);plots.put(t.id,t);offers.put(t.id,o);
            if(o.price>0)plugin.adjust(p,"coins",o.price,"Возврат");throw new IllegalArgumentException("Ошибка записи");
        }
        plugin.data.set(wallet,balance);plugin.data.set("abandoned."+t.id,null);
        plugin.hub.notice(t.owner,where(t)+" • "+p.getName()+" • +"+o.price+" • забрать через /ah");plugin.audit(p,"accepted "+o);p.closeInventory();plugin.say(p,"✓ "+where(t));
    }
    void cleanup(){
        if(!settings.getBoolean("cleanup.enabled",true))return;
        int months=Math.clamp(settings.getInt("cleanup.months",11),1,1200);
        long limit=java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).minusMonths(months).toInstant().toEpochMilli();
        for(var t:new ArrayList<>(plots.values())){
            if(!clan(t).isEmpty()||leased(t))continue;
            String k="abandoned."+t.id;
            OfflinePlayer offline=Bukkit.getOfflinePlayer(t.owner);long seen=offline.getLastPlayed();
            if(offline.isOnline()||seen==0||seen>=limit||seen>=plugin.data.getLong("warningSince."+t.id,Long.MAX_VALUE)){if(plugin.data.contains(k)){plugin.data.set(k,null);plugin.data.set("warningSince."+t.id,null);plugin.save();}continue;}
            if(!plugin.data.contains(k)){
                plugin.data.set("warningSince."+t.id,plugin.now());plugin.data.set(k,plugin.now()+Math.clamp(settings.getInt("cleanup.warning-days",14),1,365)*86400000L);
                plugin.hub.notice(t.owner,"Предупреждение • регион "+where(t)+" будет снят за неактивность");continue;
            }
            if(plugin.data.getLong(k)>plugin.now())continue;
            World world=Bukkit.getWorld(t.world);if(world==null)continue;
            Block core=world.getBlockAt(t.x,t.y,t.z);plots.remove(t.id);
            if(!store()){plots.put(t.id,t);continue;}
            if(core.getType()==t.block)core.setType(Material.AIR,false);
            plugin.data.set(k,null);plugin.save();plugin.getLogger().info("Expired region "+where(t));break;
        }
    }
    boolean expandClan(String c){
        for(var t:plots.values())if(c.equals(clan(t))){
            int r=t.radius+2;World w=Bukkit.getWorld(t.world);if(w==null||r>128)return false;
            for(var x:plots.values())if(x!=t&&x.world.equals(t.world)&&Math.abs(t.x-x.x)<=r+x.radius&&Math.abs(t.z-x.z)<=r+x.radius)return false;
            var spawn=w.getSpawnLocation();int buffer=settings.getInt("spawn-buffer",32);
            if(buffer>0&&Math.abs(t.x-spawn.getBlockX())<=r+buffer&&Math.abs(t.z-spawn.getBlockZ())<=r+buffer)return false;
            for(int d:new int[]{-r,r})if(!w.getWorldBorder().isInside(new Location(w,t.x+d,t.y,t.z+d)))return false;
            plots.put(t.id,new Plot(t.id,t.world,t.x,t.y,t.z,r,t.owner,t.name,t.type,t.block,t.members));
            if(store())return true;plots.put(t.id,t);return false;
        }
        return false;
    }
    enum Flag { PVP, CHESTS, DOORS, WATER, LAVA, MOBS, MECHANISMS, ANIMALS, EXPLOSIONS, FIRE, PISTONS, HOPPERS, PEARLS, VEHICLES }
    String clan(Plot t){return t.type.equals("clan")?t.name:"";}
    boolean hasClan(String c){return plots.values().stream().anyMatch(t->c.equals(clan(t)));}
    boolean canBuild(Plot t,Player p){
        if(!clan(t).isEmpty())return p.hasPermission("mayak.claim.bypass")||plugin.clans.role(clan(t),p.getUniqueId())>=Math.clamp(settings.getInt("clan-build-role",1),0,3);
        return t.allowed(p)||leased(t)&&leases.get(t.id).tenant.equals(p.getUniqueId());
    }
    boolean owns(Plot t,Player p){return clan(t).isEmpty()?t.owns(p):plugin.admin(p)||plugin.clans.role(clan(t),p.getUniqueId())==3;}
    long clanPrice(){return Math.max(1,settings.getLong("blocks.clan.price",25000));}
    boolean enabled(Plot t,Flag f){return settings.getBoolean("allowed."+f,true)&&flags(t).contains(f);}
    String label(Flag f){return switch(f){case PVP->"PvP";case DOORS->"Двери";case CHESTS->"Сундуки";case WATER->"Вода";case LAVA->"Лава";case MOBS->"Монстры";case MECHANISMS->"Механизмы";case ANIMALS->"Животные";case EXPLOSIONS->"Взрывы";case FIRE->"Огонь";case PISTONS->"Поршни";case HOPPERS->"Воронки";case PEARLS->"Жемчуг Эндера";case VEHICLES->"Транспорт";};}
    void policy(Player p){
        if(!plugin.admin(p))return;
        var m=new Mayak.Panel("Доступные флаги");
        for(var f:Flag.values()){
            boolean on=settings.getBoolean("allowed."+f,true);
            m.button(10+f.ordinal(),on?Material.LIME_DYE:Material.RED_DYE,label(f),"Разрешать владельцам включать | Выкл. блокирует флаг во всех регионах",()->{
                if(!plugin.admin(p)||on!=settings.getBoolean("allowed."+f,true))return;
                var file=new File(plugin.getDataFolder(),"protection.yml");settings.set("allowed."+f,!on);
                try{settings.save(file);}catch(IOException ex){settings.set("allowed."+f,on);throw new IllegalArgumentException(ex.toString());}
                plugin.audit(p,"global flag "+f+" "+!on);policy(p);
            });
        }
        m.button(31,Material.ARROW,"Администрирование","",()->plugin.adminPanel(p));plugin.show(p,m);
    }
    @EventHandler(ignoreCancelled=true) public void spawn(CreatureSpawnEvent e){
        if(e.getEntity() instanceof Animals animal&&!(animal instanceof org.bukkit.entity.Tameable t&&t.isTamed())){var region=at(e.getLocation());if(region!=null&&!enabled(region,Flag.ANIMALS))e.setCancelled(true);}
        if(e.getEntity() instanceof Monster){var t=at(e.getLocation());if(t!=null&&!enabled(t,Flag.MOBS))e.setCancelled(true);}
    }
    private final Map<String,EnumSet<Flag>> flags=new HashMap<>();
    private EnumSet<Flag> flags(Plot t){return flags.computeIfAbsent(t.id,id->EnumSet.noneOf(Flag.class));}
    Claims(Mayak app)throws Exception{
        plugin=app;
        mark=new NamespacedKey(app,"territory");
        file=new File(app.getDataFolder(),"claims.yml");
        reload();
        if(file.exists()){
            var y=new YamlConfiguration();y.load(file);
            for(String id:y.getKeys(false)){
                var c=y.getConfigurationSection(id);
                Set<UUID> members=new HashSet<>();
                for(var s:c.getStringList("members"))members.add(UUID.fromString(s));
                if(c.contains("offer.code"))offers.put(id,new Offer(UUID.fromString(c.getString("owner")),c.contains("offer.target")?UUID.fromString(c.getString("offer.target")):null,c.getLong("offer.price"),c.getInt("offer.days"),c.getString("offer.code")));
                if(c.getLong("lease.end")>plugin.now())leases.put(id,new Lease(UUID.fromString(c.getString("lease.tenant")),c.getLong("lease.end")));
                for(String flag:c.getStringList("flags"))flags.computeIfAbsent(id,k->EnumSet.noneOf(Flag.class)).add(Flag.valueOf(flag));
                int r=c.getInt("radius");
                if(r<1||r>128)throw new IOException("Invalid radius "+id);
                plots.put(id,new Plot(id,UUID.fromString(c.getString("world")),c.getInt("x"),c.getInt("y"),c.getInt("z"),r,
                    UUID.fromString(c.getString("owner")),c.getString("name"),c.getString("type"),Material.valueOf(c.getString("block")),members));
            }
        }
        index();
        Bukkit.getPluginManager().registerEvents(this,app);
    }
    void reload()throws Exception{
        File f=new File(plugin.getDataFolder(),"protection.yml");
        if(!f.isFile())plugin.saveResource(f.getName(),false);
        var y=new YamlConfiguration();y.load(f);
        boolean updated=false;
        if(!y.contains("blocks.clan")){
            y.set("blocks.clan.material","EMERALD_BLOCK");y.set("blocks.clan.radius",24);y.set("blocks.clan.price",25000);y.set("blocks.clan.ru","&aКлановая территория");y.set("blocks.clan.en","Clan land");updated=true;
        }
        for(var flag:Flag.values())if(!y.contains("allowed."+flag)){y.set("allowed."+flag,true);updated=true;}
        if(!y.contains("clan-build-role")){y.set("clan-build-role",1);updated=true;}
        if(!y.contains("cleanup")){y.set("cleanup.enabled",true);y.set("cleanup.months",11);y.set("cleanup.warning-days",14);updated=true;}
        if(updated)y.save(f);
        for(String type:y.getConfigurationSection("blocks").getKeys(false)){
            var mat=Material.valueOf(y.getString("blocks."+type+".material"));
            int r=y.getInt("blocks."+type+".radius");
            if(!mat.isBlock()||mat.isAir()||r<1||r>128)throw new IOException("Invalid block "+type);
        }
        if(!y.contains("tnt")){
            y.set("tnt.break-blocks",false);y.set("tnt.break-core",false);y.set("tnt.hurt-players",false);y.save(f);
        }
        settings=y;
    }
    void index(){
        chunks.clear();
        for(Plot t:plots.values()){
            for(int x=(t.x-t.radius)>>4;x<=(t.x+t.radius)>>4;x++){
                for(int z=(t.z-t.radius)>>4;z<=(t.z+t.radius)>>4;z++)
                    chunks.computeIfAbsent(t.world+":"+x+":"+z,k->new ArrayList<>()).add(t);
            }
        }
    }
    boolean store(){
        var y=new YamlConfiguration();
        for(var t:plots.values()){
            var c=y.createSection(t.id);
            c.set("world",t.world.toString());c.set("x",t.x);c.set("y",t.y);c.set("z",t.z);
            c.set("radius",t.radius);c.set("owner",t.owner.toString());c.set("name",t.name);
            var o=offers.get(t.id);if(o!=null){c.set("offer.code",o.code);c.set("offer.target",o.target==null?null:o.target.toString());c.set("offer.days",o.days);c.set("offer.price",o.price);}
            if(leased(t)){var l=leases.get(t.id);c.set("lease.end",l.end);c.set("lease.tenant",l.tenant.toString());}
            c.set("type",t.type);c.set("block",t.block.name());
            c.set("flags",flags(t).stream().map(Enum::name).toList());c.set("members",t.members.stream().map(UUID::toString).toList());
        }
        try{
            var tmp=file.toPath().resolveSibling("claims.tmp");
            y.save(tmp.toFile());
            Files.move(tmp,file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            index();return true;
        }catch(IOException e){plugin.getLogger().severe(e.toString());return false;}
    }
    Plot at(Location l){
        if(l==null||l.getWorld()==null)return null;
        int x=l.getBlockX(),z=l.getBlockZ();
        var candidates=chunks.get(l.getWorld().getUID()+":"+(x>>4)+":"+(z>>4));
        if(candidates!=null)for(var t:candidates)if(t.inside(x,z))return t;
        return null;
    }
    Plot at(Block b){return b==null?null:at(b.getLocation());}
    String name(Plot t){if(!clan(t).isEmpty())return "⚑ "+plugin.clans.name(clan(t));return plugin.data.getString("names."+t.owner,t.name);}
    void tell(Player p,String ru,String en){plugin.say(p,plugin.tr(p,ru,en));}
    boolean denied(Player p,Block b){
        var t=at(b);
        if(t==null||canBuild(t,p))return false;
        if(p!=null&&notices.getOrDefault(p.getUniqueId(),0L)<plugin.now()){
            notices.put(p.getUniqueId(),plugin.now()+1250);
            tell(p,"Приват игрока "+name(t),"Claimed by "+name(t));
        }
        return true;
    }
    int limit(Player p){
        int n=Math.max(0,settings.getInt("limits."+plugin.groupName(p),settings.getInt("limit",2)));
        for(var e:p.getEffectivePermissions()){
            if(e.getValue()&&e.getPermission().matches("mayak[.]claims[.][0-9]{1,4}"))
                n=Math.max(n,Integer.parseInt(e.getPermission().substring("mayak.claims.".length())));
        }
        return plugin.quota(p,"claims",n);
    }
    int plotsTotal(){return plots.size();}
    long count(Player p){return plots.values().stream().filter(t->clan(t).isEmpty()&&t.owner.equals(p.getUniqueId())).count();}
    ItemStack item(String type,boolean en){
        String k="blocks."+type+".";
        var item=new ItemStack(Material.valueOf(settings.getString(k+"material")));
        var m=item.getItemMeta();
        m.setDisplayName(plugin.color(settings.getString(k+(en?"en":"ru"),type)));
        int d=settings.getInt(k+"radius")*2+1;
        m.setLore(List.of("§b"+d+" × "+d+" §8• §7"+(en?"Full height":"Вся высота мира"),
                en?"§fPlace to claim":"§fПоставьте для создания привата","§7/region • /region invite"));
        m.getPersistentDataContainer().set(mark,PersistentDataType.STRING,type);
        item.setItemMeta(m);return item;
    }
    String type(ItemStack item){
        return item==null||!item.hasItemMeta()?null:item.getItemMeta().getPersistentDataContainer().get(mark,PersistentDataType.STRING);
    }
    boolean overlap(Location loc,int r){
        for(var t:plots.values()){
            if(t.world.equals(loc.getWorld().getUID())&&t.inside(loc.getBlockX(),loc.getBlockZ()))return true;
            if(t.world.equals(loc.getWorld().getUID())&&Math.abs(t.x-loc.getBlockX())<=r+t.radius&&Math.abs(t.z-loc.getBlockZ())<=r+t.radius)return true;
        }
        var areas=plugin.cfg("regions").getConfigurationSection("regions");
        if(areas!=null)for(String id:areas.getKeys(false)){
            var area=areas.getConfigurationSection(id);
            if(area==null||!loc.getWorld().getName().equals(area.getString("world")))continue;
            var a=area.getIntegerList("min");var b=area.getIntegerList("max");
            if(a.size()==3&&b.size()==3&&loc.getBlockX()+r>=a.get(0)&&loc.getBlockX()-r<=b.get(0)
                &&loc.getBlockZ()+r>=a.get(2)&&loc.getBlockZ()-r<=b.get(2))return true;
        }
        return false;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void place(BlockPlaceEvent e){
        Player p=e.getPlayer();Block b=e.getBlockPlaced();
        var t=at(b);
        if(denied(p,b)||t!=null&&t.core(b)){e.setCancelled(true);return;}
        String id=type(e.getItemInHand());
        if(id==null)return;
        String guild=plugin.clans.group(p.getUniqueId());
        if(id.equals("clan")&&(plugin.clans.role(guild,p.getUniqueId())!=3||hasClan(guild))){e.setCancelled(true);plugin.say(p,"Только лидер • один регион на клан");return;}
        String k="blocks."+id+".";
        int r=settings.getInt(k+"radius");
        Location l=b.getLocation();
        var spawn=b.getWorld().getSpawnLocation();
        int buffer=settings.getInt("spawn-buffer",32);
        if(!p.hasPermission("mayak.claim")||!settings.getBoolean("enabled",true)||!settings.contains(k+"material")
            ||!b.getType().name().equals(settings.getString(k+"material"))||!e.canBuild()
            ||settings.getStringList("disabled-worlds").contains(b.getWorld().getName())){
            e.setCancelled(true);plugin.say(p,plugin.word(p,"region-claim-block-unavailable-here"));return;
        }
        if(!id.equals("clan")&&count(p)>=limit(p)){e.setCancelled(true);plugin.say(p,plugin.word(p,"region-claim-limit-reached"));return;}
        if(overlap(l,r)||!b.getWorld().getWorldBorder().isInside(l.clone().add(r,0,r))
            ||!b.getWorld().getWorldBorder().isInside(l.clone().subtract(r,0,r))
            ||(buffer>0&&Math.abs(spawn.getBlockX()-b.getX())<=buffer+r&&Math.abs(spawn.getBlockZ()-b.getZ())<=buffer+r)){
            e.setCancelled(true);plugin.say(p,plugin.word(p,"region-claim-overlaps-spawn-world-border-or-another-region"));return;
        }
        String uid=UUID.randomUUID().toString().substring(0,12);
        var area=new Plot(uid,b.getWorld().getUID(),b.getX(),b.getY(),b.getZ(),r,p.getUniqueId(),id.equals("clan")?guild:p.getName(),id,b.getType(),new HashSet<>());
        plots.put(uid,area);
        if(!store()){plots.remove(uid);e.setCancelled(true);plugin.say(p,plugin.word(p,"region-save-failed"));return;}
        plugin.say(p,plugin.word(p,"region-claim-created"));
        plugin.say(p,area.size()+" • /region • /region invite • /region delete");
        outline(p,area);
    }
    void outline(Player p,Plot t){
        int y=p.getLocation().getBlockY()+1;
        for(int i=-t.radius;i<=t.radius;i++)for(int side:new int[]{-t.radius,t.radius}){
            p.spawnParticle(Particle.END_ROD,t.x+i+.5,y,t.z+side+.5,1,0,0,0,0);
            p.spawnParticle(Particle.END_ROD,t.x+side+.5,y,t.z+i+.5,1,0,0,0,0);
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent e){
        var t=at(e.getBlock());
        if(t==null)return;
        if(t.core(e.getBlock())){
            if(leased(t)||!owns(t,e.getPlayer())){e.setCancelled(true);return;}
            e.setDropItems(false);
            checkCore(t);
        }else if(denied(e.getPlayer(),e.getBlock()))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
    public void use(PlayerInteractEvent e){
        if(e.getClickedBlock()==null)return;
        var t=at(e.getClickedBlock());
        if(t!=null&&!t.core(e.getClickedBlock())&&e.getAction()==Action.RIGHT_CLICK_BLOCK){
            Block b=e.getClickedBlock();
            if(enabled(t,Flag.MECHANISMS)&&(b.getType()==Material.LEVER||Tag.BUTTONS.isTagged(b.getType())))return;
            if(enabled(t,Flag.CHESTS)&&b.getState() instanceof Chest chest){
                if(!(chest.getInventory().getHolder() instanceof DoubleChest dc)||
                  (at(dc.getLeftSide().getInventory().getLocation())==t&&at(dc.getRightSide().getInventory().getLocation())==t))return;
            }
            if(enabled(t,Flag.DOORS)&&b.getBlockData() instanceof org.bukkit.block.data.type.Door)return;
        }
        if(t!=null&&!canBuild(t,e.getPlayer())&&e.getAction()!=Action.LEFT_CLICK_BLOCK)e.setCancelled(true);
        if(t!=null&&t.core(e.getClickedBlock())&&e.getAction()==Action.RIGHT_CLICK_BLOCK&&e.getHand()==EquipmentSlot.HAND){
            e.setCancelled(true);manage(e.getPlayer(),t);
        }
    }
    @EventHandler(ignoreCancelled=true) public void dispenser(BlockDispenseEvent e){
        if(type(e.getItem())!=null)e.setCancelled(true);
        if(e.getBlock().getBlockData() instanceof org.bukkit.block.data.Directional d &&
                at(e.getBlock())!=at(e.getBlock().getRelative(d.getFacing())))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void empty(PlayerBucketEmptyEvent e){if(denied(e.getPlayer(),e.getBlock()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void fill(PlayerBucketFillEvent e){if(denied(e.getPlayer(),e.getBlock()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void flow(BlockFromToEvent e){
        var t=at(e.getToBlock());if(t!=null&&(t.core(e.getToBlock())||!enabled(t,e.getBlock().getType()==Material.LAVA?Flag.LAVA:Flag.WATER)))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void burn(BlockBurnEvent e){if(at(e.getBlock())!=null&&(!enabled(at(e.getBlock()),Flag.FIRE)||at(e.getBlock()).core(e.getBlock())))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void fire(BlockIgniteEvent e){if(at(e.getBlock())!=null&&(!enabled(at(e.getBlock()),Flag.FIRE)||at(e.getBlock()).core(e.getBlock())))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void entity(EntityChangeBlockEvent e){
        var t=at(e.getBlock());
        if(t!=null&&(t.core(e.getBlock())||!(e.getEntity() instanceof Player p&&canBuild(t,p))))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void form(EntityBlockFormEvent e){
        var t=at(e.getBlock());if(t!=null&&t.core(e.getBlock()))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void explode(EntityExplodeEvent e){boolean tnt=e.getEntity() instanceof TNTPrimed||e.getEntity() instanceof org.bukkit.entity.minecart.ExplosiveMinecart;
        e.blockList().removeIf(b->{
            Plot t=at(b);
            if(t==null)return false;
            if(!enabled(t,Flag.EXPLOSIONS)||tnt&&!settings.getBoolean("tnt.break-blocks",false))return true;
            if(t.core(b)){
                if(!tnt||leased(t)||!settings.getBoolean("tnt.break-core",false))return true;
                checkCore(t);
            }
            return false;
        });}
    @EventHandler(ignoreCancelled=true) public void explosion(BlockExplodeEvent e){e.blockList().removeIf(b->at(b)!=null&&(at(b).core(b)||!enabled(at(b),Flag.EXPLOSIONS)));}
    boolean blocked(Block base,List<Block> moved,BlockFace dir){
        var from=at(base);if(from!=null&&!enabled(from,Flag.PISTONS))return true;
        for(var b:moved)if(at(b)!=from||at(b.getRelative(dir))!=from||from!=null&&from.core(b))return true;
        return false;
    }
    @EventHandler(ignoreCancelled=true) public void push(BlockPistonExtendEvent e){if(blocked(e.getBlock(),e.getBlocks(),e.getDirection()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void pull(BlockPistonRetractEvent e){if(blocked(e.getBlock(),e.getBlocks(),e.getDirection()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void hopper(InventoryMoveItemEvent e){
        var a=e.getSource().getLocation();var b=e.getDestination().getLocation();
        if(at(a)!=at(b)||at(a)!=null&&!enabled(at(a),Flag.HOPPERS))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){
        if(!(e.getRightClicked() instanceof Player)&&denied(e.getPlayer(),e.getRightClicked().getLocation().getBlock()))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void frame(HangingBreakEvent e){
        var area=at(e.getEntity().getLocation());
        if(area!=null&&!(e instanceof HangingBreakByEntityEvent b&&b.getRemover() instanceof Player p&&canBuild(area,p)))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void hurt(EntityDamageByEntityEvent e){
        var target=e.getEntity();
        if(!(target instanceof Hanging||target instanceof ArmorStand||target instanceof Animals||target instanceof Villager))return;
        Entity source=e.getDamager();
        if(source instanceof Projectile arrow&&arrow.getShooter() instanceof Player shooter)source=shooter;
        var t=at(target.getLocation());
        if(t!=null&&(!(source instanceof Player p)||!canBuild(t,p)))e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled=true) public void craft(org.bukkit.event.inventory.CraftItemEvent e){
        for(ItemStack item:e.getInventory().getMatrix())if(type(item)!=null){e.setCancelled(true);return;}
    }
    @EventHandler(ignoreCancelled=true) public void pearl(PlayerTeleportEvent e){
        Plot t=at(e.getTo());if(t!=null&&e.getCause()==PlayerTeleportEvent.TeleportCause.ENDER_PEARL&&!enabled(t,Flag.PEARLS))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void vehicle(org.bukkit.event.vehicle.VehicleEnterEvent e){
        var t=at(e.getVehicle().getLocation());if(t!=null&&!enabled(t,Flag.VEHICLES))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void placeVehicle(EntityPlaceEvent e){
        var t=at(e.getEntity().getLocation());if(t!=null&&e.getEntity() instanceof Vehicle&&!enabled(t,Flag.VEHICLES))e.setCancelled(true);
    }
    void checkCore(Plot t){
        Bukkit.getScheduler().runTask(plugin,()->{
            World w=Bukkit.getWorld(t.world);
            if(w==null||!w.isChunkLoaded(t.x>>4,t.z>>4)||plots.get(t.id)!=t)return;
            if(w.getBlockAt(t.x,t.y,t.z).getType()==t.block)return;
            plots.remove(t.id);
            if(!store()){plots.put(t.id,t);return;}
            flags.remove(t.id);
            var p=Bukkit.getPlayer(t.owner);
            if(p!=null)plugin.say(p,plugin.word(p,"region-core-destroyed-region-removed"));
        });
    }
    @EventHandler public void loaded(org.bukkit.event.world.ChunkLoadEvent e){
        var chunk=e.getChunk();
        var list=chunks.get(e.getWorld().getUID()+":"+chunk.getX()+":"+chunk.getZ());
        if(list!=null)for(var t:list)if((t.x>>4)==chunk.getX()&&(t.z>>4)==chunk.getZ())checkCore(t);
    }
    @EventHandler(ignoreCancelled=true) public void pvp(EntityDamageByEntityEvent e){
        if(!(e.getEntity() instanceof Player target))return;
        var zone=at(target.getLocation());
        Entity source=e.getDamager();
        if(source instanceof TNTPrimed||source instanceof org.bukkit.entity.minecart.ExplosiveMinecart){
            if(zone!=null&&!settings.getBoolean("tnt.hurt-players",false)){e.setCancelled(true);return;}
            if(source instanceof TNTPrimed tnt)source=tnt.getSource();
        }
        if(source instanceof Projectile arrow&&arrow.getShooter() instanceof Player shooter)source=shooter;
        if(source instanceof Player attacker&&!target.equals(attacker)){
            if(plugin.cfg("community").getBoolean("clan.protect-allies",true)&&plugin.clans.allied(plugin.clans.group(attacker.getUniqueId()),plugin.clans.group(target.getUniqueId())))e.setCancelled(true);
            var other=at(attacker.getLocation());
            if(zone!=null&&!enabled(zone,Flag.PVP)||other!=null&&!enabled(other,Flag.PVP))e.setCancelled(true);
        }
    }
    boolean valid(Player p,Plot t){
        return plots.get(t.id)==t&&owns(t,p)&&p.hasPermission("mayak.claim");
    }
    void manage(Player p,Plot t){
        if(!valid(p,t)){info(p,t);return;}
        var m=new Mayak.Panel(plugin.word(p,"region-region")+t.size(),54);
        m.button(4,Material.BEACON,name(t),count(p)+" / "+limit(p)+" • "+t.size()+" | "+t.x+" "+t.y+" "+t.z,()->info(p,t));
        if(clan(t).isEmpty())m.button(10,Material.PLAYER_HEAD,plugin.word(p,"region-members")+" • "+t.members.size(),plugin.word(p,"region-add-or-remove"),()->members(p,t,0));
        for(var flag:Flag.values()){
            boolean on=flags(t).contains(flag);
            String label=label(flag);
            boolean allowed=settings.getBoolean("allowed."+flag,true);
            m.button(flag.ordinal()<7?11+flag.ordinal():flag.ordinal()+11+9,!allowed?Material.BARRIER:on?Material.LIME_DYE:Material.RED_DYE,label+" • "+plugin.word(p,allowed&&on?"active":"inactive"),
                switch(flag){
                    case PVP -> "Разрешить урон между игроками";
                    case MOBS -> "Разрешить появление монстров";
                    case WATER,LAVA -> "Разрешить течение внутрь региона и в нём";
                    case MECHANISMS -> "Гостям доступны кнопки и рычаги";
                    default -> plugin.word(p,"region-click-to-toggle-for-visitors");
                },()->{
                if(!valid(p,t)||flags(t).contains(flag)!=on)return;
                if(!settings.getBoolean("allowed."+flag,true)){plugin.say(p,"Флаг отключён администрацией");return;}
                if(on)flags(t).remove(flag);else flags(t).add(flag);
                if(!store()){if(on)flags(t).add(flag);else flags(t).remove(flag);throw new IllegalArgumentException("I/O");}
                plugin.audit(p,"region "+t.id+" "+flag+" "+!on);manage(p,t);
            });
        }
        if(clan(t).isEmpty()&&t.owner.equals(p.getUniqueId())){
            if(leased(t))m.button(22,Material.CLOCK,"Сдано в аренду",plugin.community.name(leases.get(t.id).tenant)+" | "+java.time.Instant.ofEpochMilli(leases.get(t.id).end),()->{});
            else{
                m.button(38,Material.NAME_TAG,"Передать","Введите ник • получатель подтвердит в /region market",()->plugin.ask(p,"Игрок онлайн",v->offer(p,t,plugin.online(v).getUniqueId(),0,0)));
                m.button(40,Material.GOLD_BLOCK,"Продать","Укажите цену в монетах",()->plugin.ask(p,"Цена",v->offer(p,t,null,plugin.amount(v),0)));
                m.button(42,Material.CLOCK,"Сдать в аренду","Доступ к строительству на 1–365 дней",()->plugin.ask(p,"Введите цену и дни, например 1000 7",v->{String[] args=v.trim().split(" +");check(args.length==2,"Цена и дни");int days=Integer.parseInt(args[1]);check(days>0&&days<=365,"1–365");offer(p,t,null,plugin.amount(args[0]),days);}));
            }
            m.button(49,Material.MAP,"Мои объявления","Управление через биржу",()->land(p,0));
        }
        m.button(21,Material.BLAZE_POWDER,plugin.word(p,"region-borders"),t.size(),()->{p.closeInventory();outline(p,t);});
        m.button(23,Material.REDSTONE_BLOCK,plugin.word(p,"region-remove-region"),"/region delete confirm",()->{
            if(valid(p,t)&&at(p.getLocation())==t)plugin.run(p,"region","delete");
        });
        m.button(45,Material.ARROW,"/region","",()->menu(p));
        m.button(46,Material.CLOCK,plugin.word(p,"region-refresh"),"",()->manage(p,t));
        m.button(35,Material.BARRIER,plugin.word(p,"button-close"),"",p::closeInventory);
        plugin.show(p,m);
    }
    void members(Player p,Plot t,int page){
        if(!valid(p,t))return;
        var list=new ArrayList<>(t.members);
        Bukkit.getOnlinePlayers().stream().filter(p::canSee).map(Player::getUniqueId)
            .filter(id->!id.equals(t.owner)&&!t.members.contains(id)).forEach(list::add);
        var m=new Mayak.Panel(plugin.word(p,"region-members")+" • "+(page+1));
        for(int i=page*27;i<Math.min(list.size(),page*27+27);i++){
            UUID id=list.get(i);boolean remove=t.members.contains(id);
            var user=Bukkit.getPlayer(id);
            String nick=user==null?plugin.data.getString("names."+id,id.toString()):user.getName();
            m.button(i%27,remove?Material.RED_DYE:Material.PLAYER_HEAD,nick,remove?plugin.word(p,"region-remove"):plugin.word(p,"region-add"),()->{
                if(!valid(p,t)||t.members.contains(id)!=remove)return;
                if(remove)t.members.remove(id);else t.members.add(id);
                if(!store()){if(remove)t.members.add(id);else t.members.remove(id);throw new IllegalArgumentException("I/O");}
                plugin.audit(p,"region "+t.id+" "+id+" "+!remove);members(p,t,page);
            });
        }
        if(page>0)m.button(27,Material.ARROW,"←","",()->members(p,t,page-1));
        if(page*27+27<list.size())m.button(35,Material.ARROW,"→","",()->members(p,t,page+1));
        m.button(31,Material.NETHER_STAR,plugin.word(p,"prev"),"",()->manage(p,t));
        plugin.show(p,m);
    }
    void info(Player p,Plot t){
        plugin.say(p,plugin.word(p,"region-your-regions")+count(p)+" / "+limit(p)+" • "+plots.size()+plugin.tr(p," всего"," total"));
        plugin.say(p,"§b"+t.type+" §f"+t.size()+" §8• §f"+plugin.word(p,"owner")+" "+name(t));
        plugin.say(p,"§7"+t.x+" / "+t.y+" / "+t.z+" §8• §b"+t.members.size()+" §7/region invite");
        plugin.say(p,"PvP "+plugin.word(p,enabled(t,Flag.PVP)?"active":"inactive")+" • "+plugin.word(p,"region-chests")+" "+plugin.word(p,enabled(t,Flag.CHESTS)?"active":"inactive")+" • "+plugin.word(p,"region-doors")+" "+plugin.word(p,enabled(t,Flag.DOORS)?"active":"inactive"));
        for(UUID id:t.members)plugin.say(p,"+ "+plugin.data.getString("names."+id,id.toString()));
        outline(p,t);
    }
    void menu(Player p){
        var m=new Mayak.Panel(plugin.word(p,"region-claims"));m.design("regions",19,23,28,31);
        int i=10;
        for(String type:settings.getConfigurationSection("blocks").getKeys(false)){
            if(i>=26)break;
            String k="blocks."+type+".";
            int d=1+2*settings.getInt(k+"radius");
            long price=type.equals("clan")?clanPrice():settings.getLong(k+"price");
            m.button(i,Material.valueOf(settings.getString(k+"material")),plugin.color(settings.getString(k+(plugin.english(p)?"en":"ru"),type)),
                d+"×"+d+" • "+price+" ◆ • /region buy "+type,()->plugin.run(p,"region","buy",type));
            i+=2;
        }
        m.button(19,Material.GOLD_INGOT,"Биржа земель","Аренда, продажа, входящие передачи",()->land(p,0));
        m.button(23,Material.COMPARATOR,plugin.word(p,"region-manage"),"/region manage",()->plugin.run(p,"region","manage"));
        m.button(28,Material.MAP,count(p)+" / "+limit(p),"/region list",()->plugin.run(p,"region","list"));
        m.button(31,Material.COMPASS,"/region info",plugin.word(p,"owner"),()->plugin.run(p,"region","info"));
        m.button(34,Material.NETHER_STAR,"/menu",plugin.word(p,"navigation"),()->plugin.open(p,"menu",0));
        plugin.show(p,m);
    }
    void command(Player p,String cmd,String[] a){
        var id=p.getUniqueId();
        String action=a.length==0?"menu":a[0].toLowerCase(Locale.ROOT);
        if(action.equals("market")){land(p,0);return;}
        if(action.equals("invite")||action.equals("invate")){invite(p,plugin.arg(a,1),a.length>2?a[2]:"");return;}
        if(action.equals("remove")||action.equals("kick")){
            cmd=action.equals("invite")||action.equals("invate")?"trust":"untrust";
            a=new String[]{plugin.arg(a,1)};
        }else if(action.equals("delete")){
            cmd="unclaim";action=a.length>1?a[1]:"";
        }else if(action.equals("manage")||action.equals("border")){
            var current=at(p.getLocation());
            if(current==null){plugin.say(p,plugin.word(p,"wild"));return;}
            if(action.equals("manage"))manage(p,current);else outline(p,current);return;
        }else cmd="claim";
        if(cmd.equals("claim")&&!Set.of("buy","give","menu","info","list").contains(action))throw new IllegalArgumentException("/region info | list | buy small|medium|large");
        if(cmd.equals("claim")){
            if(action.equals("menu")){menu(p);return;}
            if(action.equals("list")){
                plugin.say(p,count(p)+" / "+limit(p));
                for(var t:plots.values())if(t.owner.equals(id)||!clan(t).isEmpty()&&clan(t).equals(plugin.clans.group(id)))plugin.say(p,t.type+" "+t.size()+" • "+(Bukkit.getWorld(t.world)==null?"?":Bukkit.getWorld(t.world).getName())+" "+t.x+" "+t.y+" "+t.z);
                return;
            }
            if(action.equals("give")||action.equals("buy")){
                boolean gift=action.equals("give");
                if(gift&&!plugin.admin(p))throw new IllegalArgumentException("No permission");
                Player q=gift?plugin.online(plugin.arg(a,1)):p;
                String type=plugin.slug(plugin.arg(a,gift?2:1));
                if(!settings.contains("blocks."+type))throw new IllegalArgumentException("/region buy "+settings.getConfigurationSection("blocks").getKeys(false));
                if(q.getInventory().firstEmpty()<0)throw new IllegalArgumentException("Inventory full");
                if(!settings.getBoolean("enabled",true)||!plugin.enabled("claims"))throw new IllegalArgumentException("Module disabled");
                if(!type.equals("clan")&&!gift&&count(q)>=limit(q))throw new IllegalArgumentException(plugin.word(p,"region-claim-limit"));
                long price=settings.getLong("blocks."+type+".price");
                ItemStack block=item(type,plugin.english(q));
                if(type.equals("clan")){
                    String c=plugin.clans.group(q.getUniqueId());
                    if(!gift&&(plugin.clans.role(c,q.getUniqueId())!=3||hasClan(c)))throw new IllegalArgumentException("Нужен лидер без клановой территории");
                    price=clanPrice();
                }
                if(!gift&&price>0)plugin.adjust(p,"coins",-price,"claim "+type);
                q.getInventory().addItem(block);
                if(gift)plugin.audit(p,"claim give "+q.getName()+" "+type);
                plugin.say(q,"+ "+block.getItemMeta().getDisplayName());return;
            }
        }
        Plot t=at(p.getLocation());
        if(t==null){plugin.say(p,plugin.word(p,"wild")+" • "+count(p)+" / "+limit(p));return;}
        if(cmd.equals("claim")){info(p,t);return;}
        if(!owns(t,p))throw new IllegalArgumentException("No permission");
        if(cmd.equals("unclaim")){check(!leased(t),"Регион сдан в аренду");
            if(!action.equals("confirm")||!t.id.equals(removals.get(id))||deadlines.getOrDefault(id,0L)<plugin.now()){
                removals.put(id,t.id);deadlines.put(id,plugin.now()+15000);plugin.say(p,t.size()+" • /region delete confirm • 15s");return;
            }
            if(p.getInventory().firstEmpty()<0)throw new IllegalArgumentException("Inventory full");
            Block b=p.getWorld().getBlockAt(t.x,t.y,t.z);
            boolean valid=b.getType()==t.block&&settings.getString("blocks."+t.type+".material","").equals(t.block.name());
            if(!valid&&!plugin.admin(p))throw new IllegalArgumentException("/region • admin");
            plots.remove(t.id);
            if(!store()){plots.put(t.id,t);throw new IllegalArgumentException("SQL / IO");}
            removals.remove(id);deadlines.remove(id);
            flags.remove(t.id);
            if(valid){
                b.setType(Material.AIR,false);
                if(t.owner.equals(id))p.getInventory().addItem(item(t.type,plugin.english(p)));
            }
            plugin.audit(p,"unclaim "+t.id+" "+t.name);plugin.say(p,"OK");return;
        }
        if(!clan(t).isEmpty())throw new IllegalArgumentException("/clan roles");
        UUID who=plugin.known(plugin.arg(a,0));
        if(t.owner.equals(who))throw new IllegalArgumentException("Owner");
        boolean add=cmd.equals("trust");
        if((add?t.members.add(who):t.members.remove(who))){
            if(!store()){
                if(add)t.members.remove(who);else t.members.add(who);
                throw new IllegalArgumentException("IO");
            }
        }
        plugin.say(p,(add?"+ ":"− ")+a[0]);info(p,t);
    }
}
