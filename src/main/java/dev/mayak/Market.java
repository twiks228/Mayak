package dev.mayak;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.*;
import dev.mayak.Mayak.Panel;

final class Market implements Listener {
    final Mayak a;
    Market(Mayak app){a=app;}
    String shop(UUID id){return "stalls."+id+".";}
    String owner(String key){return a.data.getString(key+"owner","");}
    boolean system(String key){return owner(key).equals("server");}
    boolean access(Player p,String k){return p.hasPermission("mayak.use")&&a.enabled("market")&&a.enabled("economy")&&p.hasPermission(k.equals("auction.")?"mayak.feature.ah":"mayak.feature.shop");}
    boolean manages(Player p,String key){return key.equals("auction.")||owner(key).equals(p.getUniqueId().toString())||system(key)&&a.admin(p);}
    void check(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
    List<String> keys(String path){
        var section=a.data.getConfigurationSection(path);return section==null?List.of():new ArrayList<>(section.getKeys(false));
    }
    void create(Player p,boolean server){
        check(a.admin(p)&&access(p,"shop"),"Только администратор");
        var v=p.getWorld().spawn(p.getLocation(),Villager.class);
        v.setAI(false);v.setInvulnerable(true);v.setPersistent(true);v.setSilent(true);v.setAdult();
        v.setCustomName(server?"§6Магазин сервера":"§aСвободная лавка");v.setCustomNameVisible(true);
        String k=shop(v.getUniqueId());a.data.set(k+"owner",server?"server":"free");a.data.set(k+"name",server?"Сервер":"Свободно");a.data.set(k+"location",v.getLocation());
        a.audit(p,"shop create "+v.getUniqueId());p.closeInventory();
    }
    @EventHandler public void click(PlayerInteractEntityEvent e){
        if(!(e.getRightClicked() instanceof Villager v))return;
        String k=shop(v.getUniqueId());if(owner(k).isEmpty())return;
        e.setCancelled(true);Player p=e.getPlayer();
        if(!access(p,k)||e.getHand()!=EquipmentSlot.HAND||!p.hasPermission("mayak.use")||!a.enabled("market"))return;
        if(!owner(k).equals("free")){browse(p,k,0,0);return;}
        Panel m=new Panel("Свободная лавка");
        m.button(13,Material.EMERALD,"Занять бесплатно","Одна лавка на игрока | Выставляйте вещи из руки",()->{
            check(access(p,k)&&v.isValid()&&p.getWorld()==v.getWorld()&&p.getLocation().distanceSquared(v.getLocation())<36&&owner(k).equals("free"),"Лавка недоступна");
            for(String id:keys("stalls"))check(!owner("stalls."+id+".").equals(p.getUniqueId().toString()),"У вас уже есть лавка");
            a.data.set(k+"owner",p.getUniqueId().toString());a.data.set(k+"name",p.getName());v.setCustomName("§bЛавка • "+p.getName());a.save();browse(p,k,0,0);
        });a.show(p,m);
    }
    @EventHandler public void protect(EntityDamageEvent e){if(e.getEntity() instanceof Villager&&!owner(shop(e.getEntity().getUniqueId())).isEmpty())e.setCancelled(true);}
    @EventHandler public void transform(EntityTransformEvent e){if(e.getEntity() instanceof Villager&&!owner(shop(e.getEntity().getUniqueId())).isEmpty())e.setCancelled(true);}
    void directory(Player p,int page){
        check(access(p,"shop"),"Нет доступа к лавкам");
        Panel m=new Panel("Лавки • "+(page+1));m.design("shops",28,29,31,33);var ids=keys("stalls");
        for(int i=page*27;i<Math.min(ids.size(),page*27+27);i++){
            String k="stalls."+ids.get(i)+".";Location l=a.data.getLocation(k+"location");
            m.button(i%27,Material.VILLAGER_SPAWN_EGG,a.data.getString(k+"name","Лавка"),(l==null?"":l.getBlockX()+" "+l.getBlockY()+" "+l.getBlockZ())+" | "+(owner(k).equals("free")?"Занять можно у жителя":"Открыть витрину"),()->{
                check(!owner(k).equals("free"),"Нажмите ПКМ на жителя");browse(p,k,0,0);
            });
        }
        if(page>0)m.button(27,Material.ARROW,"←","",()->directory(p,page-1));
        if(ids.size()>27*page+27)m.button(35,Material.ARROW,"→","",()->directory(p,page+1));
        if(a.admin(p)){
            m.button(28,Material.BELL,"Создать торговца","На вашем месте • бесконечные товары | Шаблон копируется из руки",()->create(p,true));
            m.button(29,Material.OAK_SIGN,"Свободный житель","Игрок сможет занять через ПКМ",()->create(p,false));
        }
        if(ids.isEmpty())m.button(13,Material.PAPER,"Лавок пока нет","Посетите аукцион",()->browse(p,"auction.",0,0));
        m.button(31,Material.CHEST,"Аукцион","/ah",()->browse(p,"auction.",0,0));
        m.button(33,Material.ARROW,"Главное меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    int category(ItemStack item){
        if(item.getType().isBlock())return 1;
        if(item.getType().isEdible())return 2;
        if(item.getType().getMaxDurability()>0)return 3;return 4;
    }
    int limit(Player p,String f,int fallback){
        int n=a.cfg("rift").getInt("market."+f,fallback);String prefix="mayak."+f+".";
        for(var e:p.getEffectivePermissions())if(e.getValue()&&e.getPermission().startsWith(prefix)&&e.getPermission().substring(prefix.length()).matches("[0-9]{1,4}"))n=Math.max(n,Integer.parseInt(e.getPermission().substring(prefix.length())));
        return a.quota(p,f,n);
    }
    boolean expired(String path){return a.data.getLong(path+".expires",Long.MAX_VALUE)<=a.now();}
    long price(Material mat){
        long base=a.cfg("rift").getLong("buyback."+mat);
        int delta=a.cfg("rift").getBoolean("market.dynamic",true)?a.data.getInt("demand."+mat):0;
        return Math.max(1,Math.round(Math.clamp(base,1L,100000000L)*(100+delta)/100.0));
    }
    void demand(Material mat,int count){
        String k="demand."+mat;a.data.set(k,Math.clamp(a.data.getInt(k)+Integer.signum(count)*Math.max(1,Math.abs(count)/8),-50,100));a.save();
    }
    boolean plain(ItemStack i,Material mat){return i!=null&&i.isSimilar(new ItemStack(mat));}
    void sell(Player p){
        check(access(p,"shop"),"Нет доступа");Panel m=new Panel("Скупка • цена за штуку",54);int slot=0;
        for(String key:a.cfg("rift").getConfigurationSection("buyback").getKeys(false)){
            Material mat=Material.matchMaterial(key);if(mat==null||!mat.isItem()||mat.isAir()||slot>=45)continue;
            long unit=price(mat);m.button(slot++,mat,key,unit+" монет • за штуку | Возьмите обычный стак в руку",()->{
                ItemStack stack=p.getInventory().getItemInMainHand().clone();check(plain(stack,mat),"Возьмите обычный ресурс в руку");
                long sum=unit*stack.getAmount();Panel ask=new Panel("Подтверждение");
                ask.button(12,mat,"Продать за "+sum,stack.getAmount()+" шт.",()->{
                    check(access(p,"shop")&&price(mat)==unit&&a.cfg("rift").contains("buyback."+mat)&&p.getInventory().getItemInMainHand().equals(stack),"Цена или предмет изменились");
                    p.getInventory().setItemInMainHand(null);
                    try{a.adjust(p,"coins",sum,"Скупка "+mat);}catch(RuntimeException ex){p.getInventory().setItemInMainHand(stack);throw ex;}
                    demand(mat,-stack.getAmount());sell(p);
                });
                ask.button(14,Material.RED_DYE,"Отмена","",()->sell(p));a.show(p,ask);
            });
        }
        m.button(49,Material.ARROW,"Меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    void orders(Player p,int page){
        check(access(p,"auction."),"Нет доступа");String me=p.getUniqueId().toString();
        var list=keys("orders").stream().filter(id->!a.data.getBoolean("orders."+id+".done")||me.equals(owner("orders."+id+"."))).toList();
        Panel m=new Panel("Заказы • "+list.size());m.design("orders",31,33);int n=Math.min(page,Math.max(0,(list.size()-1)/27));
        for(int i=n*27;i<Math.min(n*27+27,list.size());i++){
            String k="orders."+list.get(i)+".",buyer=owner(k);boolean mine=buyer.equals(me),done=a.data.getBoolean(k+"done");
            var mat=Material.valueOf(a.data.getString(k+"item"));int qty=a.data.getInt(k+"qty");long amount=a.data.getLong(k+"amount");
            m.button(i%27,mat,qty+" × "+mat,amount+" монет за всё | "+(mine?(done?"Забрать товар":"Отменить с возвратом денег"):"Отдать обычный ресурс из руки"),()->{
                Panel confirm=new Panel("Заказ • "+amount);
                confirm.button(12,mat,"Подтвердить",qty+" шт. | "+(mine?(done?"Получить предметы":"Вернуть оплату"):"Передать заказчику"),()->{
                    check(access(p,"auction.")&&buyer.equals(owner(k))&&done==a.data.getBoolean(k+"done"),"Заказ уже изменился");
                    if(mine){
                        if(done){int free=p.getInventory().firstEmpty();check(free>=0,"Освободите слот");p.getInventory().setItem(free,new ItemStack(mat,qty));}
                        else a.adjust(p,"coins",amount,"Возврат заказа");
                        a.data.set(k.substring(0,k.length()-1),null);
                    }else{
                        ItemStack held=p.getInventory().getItemInMainHand().clone();
                        check(!done&&plain(held,mat)&&held.getAmount()>=qty,"Недостаточно обычного ресурса в руке");
                        ItemStack left=held.clone();left.setAmount(held.getAmount()-qty);p.getInventory().setItemInMainHand(left);
                        try{a.adjust(p,"coins",amount,"Выполнение заказа");}catch(RuntimeException ex){p.getInventory().setItemInMainHand(held);throw ex;}
                        a.data.set(k+"done",true);demand(mat,qty);a.hub.notice(UUID.fromString(buyer),"Готов заказ "+qty+" × "+mat+" • /orders");
                    }
                    a.audit(p,"order "+k+" "+amount);orders(p,n);
                });
                confirm.button(14,Material.RED_DYE,"Назад","",()->orders(p,n));a.show(p,confirm);
            });
        }
        m.button(31,Material.WRITABLE_BOOK,"Создать заказ","Введите материал, количество и общую цену | Пример • DIAMOND 8 500 | Деньги резервируются сразу",()->a.ask(p,"Пример • DIAMOND 8 500",v->{
            String[] parts=v.trim().split(" +");check(parts.length==3,"Материал количество цена");
            Material mat=Material.matchMaterial(parts[0].toUpperCase(Locale.ROOT));long qty=a.amount(parts[1]),amount=a.amount(parts[2]);
            check(mat!=null&&mat.isItem()&&!mat.isAir()&&qty<=mat.getMaxStackSize()&&amount<=a.cfg("community").getLong("market.max-price",100000000),"Проверьте материал, размер стака и цену");
            Panel ask=new Panel("Зарезервировать "+amount+"?");
            ask.button(12,mat,"Заказать "+qty+" × "+mat,"Списать "+amount+" монет",()->{
                check(access(p,"auction.")&&keys("orders").stream().filter(i->owner("orders."+i+".").equals(me)).count()<limit(p,"orders",5),"Достигнут лимит заказов");
                a.adjust(p,"coins",-amount,"Резерв заказа");String k="orders."+UUID.randomUUID()+".";
                a.data.set(k+"owner",me);a.data.set(k+"item",mat.name());a.data.set(k+"qty",(int)qty);a.data.set(k+"amount",amount);a.save();orders(p,0);
            });
            ask.button(14,Material.RED_DYE,"Отмена","",()->orders(p,n));a.show(p,ask);
        }));
        if(n>0)m.button(27,Material.ARROW,"←","",()->orders(p,n-1));
        if((n+1)*27<list.size())m.button(35,Material.ARROW,"→","",()->orders(p,n+1));
        m.button(33,Material.ARROW,"Меню","",()->a.open(p,"menu",0));a.show(p,m);
    }
    void customize(Player p,String k){
        check(access(p,k)&&manages(p,k),"Только владелец");
        var entity=Bukkit.getEntity(UUID.fromString(k.split("[.]")[1]));check(entity instanceof Villager,"Подойдите к жителю");Villager v=(Villager)entity;
        Panel m=new Panel("Оформление лавки");
        m.button(4,Material.NAME_TAG,"Имя","До 24 символов, цвета &",()->a.ask(p,"Введите имя",name->{
            check(manages(p,k)&&v.isValid()&&name.length()<=24&&!name.isBlank(),"Проверьте имя и права");
            v.setCustomName(a.color(name));a.data.set(k+"name",a.color(name));a.save();customize(p,k);
        }));
        int i=10;
        for(var job:List.of(Villager.Profession.FARMER,Villager.Profession.LIBRARIAN,Villager.Profession.ARMORER,Villager.Profession.CLERIC,Villager.Profession.FISHERMAN)){
            m.button(i++,Material.EMERALD,job.toString(),"Изменить профессию",()->{
                check(manages(p,k)&&v.isValid(),"Лавка недоступна");v.setProfession(job);customize(p,k);
            });
        }
        int slots=a.data.getInt(k+"capacity",9);long cost=Math.max(1,a.cfg("rift").getLong("market.expand",5000));
        if(!system(k))m.button(22,Material.CHEST,"Вместимость • "+slots,"Купить 9 мест за "+cost,()->{
            check(manages(p,k)&&a.data.getInt(k+"capacity",9)==slots&&slots+9<=a.cfg("community").getInt("market.max-lots",500),"Расширение недоступно");
            a.adjust(p,"coins",-cost,"Расширение лавки");a.data.set(k+"capacity",slots+9);a.save();customize(p,k);
        });
        m.button(31,Material.ARROW,"Назад","",()->browse(p,k,0,0));a.show(p,m);
    }
    String search(ItemStack item){
        var meta=item.getItemMeta();
        return (item.getType().name()+" "+(meta!=null&&meta.hasDisplayName()?ChatColor.stripColor(meta.getDisplayName()):"")).toLowerCase(Locale.ROOT);
    }
    void browse(Player p,String k,int cat,int page){
        check(access(p,k),"Нет доступа");boolean ah=k.equals("auction.");String root=k+"lots";
        String pref=a.key(p)+"auction.";int sort=ah?a.data.getInt(pref+"sort"):0;
        String query=ah?a.data.getString(pref+"search",""):"";
        var list=new ArrayList<>(keys(root).stream().filter(id->{
            ItemStack item=a.data.getItemStack(root+"."+id+".item");return item!=null&&(cat==0||category(item)==cat)&&(!ah||search(item).contains(query)&&(!a.data.getBoolean(pref+"stars")||a.data.getBoolean(pref+"fav."+id))&&(!expired(root+"."+id)||mine(p,root+"."+id,k)));
        }).toList());
        if(ah){Collections.reverse(list);if(sort>0)list.sort(Comparator.comparingLong(id->a.data.getLong(root+"."+id+".price")*(sort==1?1:-1)));}
        int n=Math.min(page,Math.max(0,(list.size()-1)/27));
        Panel m=new Panel((ah?"Аукцион":a.data.getString(k+"name","Лавка"))+" • "+list.size(),45);
        for(int i=n*27;i<Math.min(list.size(),n*27+27);i++){
            String path=root+"."+list.get(i);ItemStack item=a.data.getItemStack(path+".item");
            long price=a.data.getLong(path+".price");boolean mine=mine(p,path,k);
            m.button(i%27,item.getType(),"Лот", "",()->confirm(p,k,path,item.clone(),price,cat,n));
            if(ah){
                String favorite=pref+"fav."+list.get(i);
                m.right.put(i%27,()->{a.data.set(favorite,a.data.getBoolean(favorite)?null:true);a.save();browse(p,k,cat,n);});
            }
            var icon=item.clone();var meta=icon.getItemMeta();var lore=meta.hasLore()?new ArrayList<>(meta.getLore()):new ArrayList<String>();
            lore.add("§6"+price+" монет §7• за весь лот");lore.add("§7"+a.data.getString(path+".name"));lore.add(mine?"§eСнять с продажи":"§aОткрыть покупку");
            if(ah){lore.add("§eПКМ • избранное "+(a.data.getBoolean(pref+"fav."+list.get(i))?"★":"☆"));if(a.data.contains(path+".expires"))lore.add(expired(path)?"§cИстёк • заберите товар":"§7До "+java.time.Instant.ofEpochMilli(a.data.getLong(path+".expires")));}
            meta.setLore(lore);icon.setItemMeta(meta);m.inventory.setItem(i%27,icon);
        }
        if(ah){
            m.design("auction",28,30,31,32,33,36,38,40,42,44);
            m.button(36,Material.SPYGLASS,"Поиск • "+query,"Материал или название | Введите - для сброса",()->a.ask(p,"Поиск • - для сброса",v->{a.data.set(pref+"search",v.equals("-")?null:v.toLowerCase(Locale.ROOT));a.save();browse(p,k,0,0);}));
            m.button(38,Material.COMPARATOR,List.of("Новые","Дешевле","Дороже").get(sort),"Сменить сортировку",()->{a.data.set(pref+"sort",(sort+1)%3);a.save();browse(p,k,cat,0);});
            m.button(40,Material.NETHER_STAR,a.data.getBoolean(pref+"stars")?"Показать все":"Избранное","ПКМ по предмету",()->{a.data.set(pref+"stars",!a.data.getBoolean(pref+"stars"));a.save();browse(p,k,cat,0);});
            m.button(42,Material.BOOK,"История покупок","Все площадки",()->a.lines(p,"Покупки",pref+"history",0));
            m.button(44,Material.CHEST,"Сброс фильтров","Все товары и истёкшие лоты",()->{a.data.set(pref+"stars",false);a.data.set(pref+"search",null);a.save();browse(p,k,0,0);});
        }else if(manages(p,k))m.button(40,Material.NAME_TAG,"Улучшить лавку","Имя, профессия и вместимость",()->customize(p,k));
        if(list.isEmpty())m.button(13,Material.PAPER,"Нет товаров","Переключите категорию или выставьте предмет",()->browse(p,k,0,0));
        if(n>0)m.button(27,Material.ARROW,"←","",()->browse(p,k,cat,n-1));
        if(list.size()>27*n+27)m.button(35,Material.ARROW,"→","",()->browse(p,k,cat,n+1));
        m.button(28,Material.HOPPER,List.of("Все","Блоки","Еда","Снаряжение","Прочее").get(cat),"Следующая категория",()->browse(p,k,(cat+1)%5,0));
        if(manages(p,k))m.button(30,Material.EMERALD,"Выставить из руки",system(k)?"Бесконечная продажа • только админ":"Будет изъят весь стак | Введите цену за весь лот",()->offer(p,k));
        String wallet="proceeds."+p.getUniqueId();
        m.button(32,Material.GOLD_INGOT,"Забрать • "+a.data.getLong(wallet),"Выручка со всех торговых площадок",()->{
            check(access(p,k),"Нет доступа");long amount=a.data.getLong(wallet);check(amount>0,"Нет выручки");a.adjust(p,"coins",amount,"Торговля");a.data.set(wallet,null);a.save();browse(p,k,cat,n);
        });
        if(!ah&&a.admin(p))m.button(29,Material.TNT,"Удалить жителя","Только пустая лавка без товаров | Нажмите для подтверждения",()->{
            Panel confirm=new Panel("Удалить лавку?");
            confirm.button(12,Material.RED_CONCRETE,"Удалить","Все товары должны быть сняты",()->{
                check(a.admin(p)&&keys(root).isEmpty(),"Сначала снимите лоты");
                var v=Bukkit.getEntity(UUID.fromString(k.split("[.]")[1]));check(v instanceof Villager,"Подойдите к жителю");
                v.remove();a.data.set(k.substring(0,k.length()-1),null);a.audit(p,"remove "+k);directory(p,0);
            });
            confirm.button(14,Material.ARROW,"Назад","",()->browse(p,k,cat,n));a.show(p,confirm);
        });
        m.button(31,Material.CLOCK,"Обновить","",()->browse(p,k,cat,n));
        m.button(33,Material.ARROW,"Все магазины","",()->directory(p,0));
        if(!ah&&manages(p,k)&&!system(k))m.button(34,Material.OAK_DOOR,"Освободить лавку","Сначала снимите все лоты",()->{
            check(manages(p,k)&&keys(root).isEmpty(),"Снимите лоты");var v=Bukkit.getEntity(UUID.fromString(k.split("[.]")[1]));check(v instanceof Villager,"Подойдите к жителю");
            v.setCustomName("§aСвободная лавка");a.data.set(k+"owner","free");a.data.set(k+"name","Свободно");a.save();directory(p,0);
        });
        a.show(p,m);
    }
    boolean mine(Player p,String path,String k){return system(k)?a.admin(p):p.getUniqueId().toString().equals(a.data.getString(path+".seller"));}
    void offer(Player p,String k){
        var stack=p.getInventory().getItemInMainHand().clone();
        check(!stack.getType().isAir()&&stack.getAmount()<=stack.getMaxStackSize(),"Возьмите товар в основную руку");
        a.ask(p,"Цена за "+stack.getAmount()+" шт. • целое число",value->{
            long price=a.amount(value);check(price<=a.cfg("community").getLong("market.max-price",100000000),"Цена выше лимита");
            Panel m=new Panel("Выставить за "+price+"?");
            m.inventory.setItem(4,stack.clone());
            m.button(12,Material.LIME_CONCRETE,"Выставить",system(k)?"Товар не закончится":"Передать весь стак на хранение",()->{
                check(access(p,k)&&manages(p,k)&&p.hasPermission("mayak.use")&&a.enabled("market")&&p.getInventory().getItemInMainHand().equals(stack),"Товар или права изменены");
                var list=keys(k+"lots");check(list.size()<a.cfg("community").getInt("market.max-lots",500),"Площадка заполнена");
                if(k.equals("auction."))check(list.stream().filter(id->mine(p,k+"lots."+id,k)).count()<limit(p,"lots",10),"Лимит лотов • заберите истёкшие");
                else if(!system(k))check(list.size()<a.data.getInt(k+"capacity",9),"Расширьте лавку");
                String path=k+"lots."+UUID.randomUUID();
                if(k.equals("auction."))a.data.set(path+".expires",a.now()+3600000L*Math.clamp(a.cfg("rift").getInt("market.hours",72),1,8760));
                if(!system(k))p.getInventory().setItemInMainHand(null);
                a.data.set(path+".item",stack);a.data.set(path+".price",price);a.data.set(path+".seller",system(k)?"server":p.getUniqueId().toString());a.data.set(path+".name",system(k)?"Сервер":p.getName());a.save();browse(p,k,0,0);
            });
            m.button(14,Material.RED_CONCRETE,"Отмена","",()->browse(p,k,0,0));a.show(p,m);
        });
    }
    void confirm(Player p,String k,String path,ItemStack item,long price,int cat,int page){
        boolean take=mine(p,path,k);Panel m=new Panel("Лот • "+price);m.inventory.setItem(4,item.clone());
        m.button(12,Material.LIME_CONCRETE,take?"Снять с продажи":"Купить за "+price,"Баланс "+a.balance(p)+" | "+item.getAmount()+" шт.",()->{
            check((take||!expired(path))&&access(p,k)&&item.equals(a.data.getItemStack(path+".item"))&&price>0&&price==a.data.getLong(path+".price")&&take==mine(p,path,k),"Лот изменился или продан");
            int slot=p.getInventory().firstEmpty();check(slot>=0||take&&system(k),"Освободите один слот");
            if(!take){
                String target="proceeds."+a.data.getString(path+".seller");
                long next=Math.addExact(a.data.getLong(target),price);check(next<=9007199254740991L,"Слишком большая сумма");
                a.adjust(p,"coins",-price,"Покупка "+item.getType());if(!system(k))a.data.set(target,next);
            }
            
            if(!take){
                demand(item.getType(),item.getAmount());
                a.append(a.key(p)+"auction.history",java.time.Instant.now()+" | "+item.getType()+" × "+item.getAmount()+" • "+price);
                if(!system(k))a.hub.notice(UUID.fromString(a.data.getString(path+".seller")),"Продано • "+item.getType()+" +"+price+" • /ah");
            }
            if(!take||!system(k))p.getInventory().setItem(slot,item.clone());
            if(take||!system(k))a.data.set(path,null);
            a.audit(p,(take?"remove ":"buy ")+path+" "+price);browse(p,k,cat,page);
        });
        m.button(14,Material.RED_CONCRETE,"Назад","",()->browse(p,k,cat,page));a.show(p,m);
    }
}
