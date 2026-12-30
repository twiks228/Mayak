package dev.mayak;
import java.util.*;
import org.bukkit.*;
import net.milkbowl.vault.economy.*;
import static net.milkbowl.vault.economy.EconomyResponse.ResponseType.*;

final class Bridge extends AbstractEconomy {
    final Mayak plugin;
    Bridge(Mayak plugin){this.plugin=plugin;}
    static void install(Mayak plugin){
        Bukkit.getServicesManager().register(Economy.class,new Bridge(plugin),plugin,org.bukkit.plugin.ServicePriority.High);
    }
    public String getName(){return "Mayak";}
    public boolean isEnabled(){return plugin.isEnabled();}
    public boolean hasBankSupport(){return false;}
    public int fractionalDigits(){return 0;}
    public String format(double n){return String.format(Locale.ROOT,"%.0f coins",n);}
    public String currencyNamePlural(){return "coins";}
    public String currencyNameSingular(){return "coin";}
    OfflinePlayer resolve(String s){return Bukkit.getOfflinePlayer(s);}
    public boolean hasAccount(String s){return s!=null && !s.isBlank();}
    public boolean hasAccount(String s,String w){return hasAccount(s);}
    public boolean createPlayerAccount(String s){return hasAccount(s);}
    public boolean createPlayerAccount(String s,String w){return hasAccount(s);}
    public double getBalance(String s){return getBalance(resolve(s));}
    public double getBalance(String s,String w){return getBalance(s);}
    public double getBalance(OfflinePlayer p){return plugin.funds(p.getUniqueId(),"coins");}
    public double getBalance(OfflinePlayer p,String w){return getBalance(p);}
    public boolean has(String s,double a){return getBalance(s)>=a;}
    public boolean has(String s,String w,double a){return has(s,a);}
    public boolean has(OfflinePlayer p,double a){return getBalance(p)>=a;}
    public boolean has(OfflinePlayer p,String w,double a){return has(p,a);}
    EconomyResponse change(OfflinePlayer p,double a,int sign){
        if(!Bukkit.isPrimaryThread())return new EconomyResponse(0,0,FAILURE,"Main thread required");
        if(!(a>=0&&a<=9007199254740991L&&a==Math.floor(a)))return new EconomyResponse(0,getBalance(p),FAILURE,"Whole coins only");
        try{plugin.adjust(p,"coins",sign*(long)a,"Vault");return new EconomyResponse(a,getBalance(p),SUCCESS,"");}
        catch(RuntimeException e){return new EconomyResponse(0,getBalance(p),FAILURE,e.getMessage());}
    }
    public EconomyResponse depositPlayer(String s,double a){return depositPlayer(resolve(s),a);}
    public EconomyResponse depositPlayer(String s,String w,double a){return depositPlayer(s,a);}
    public EconomyResponse depositPlayer(OfflinePlayer p,double a){return change(p,a,1);}
    public EconomyResponse depositPlayer(OfflinePlayer p,String w,double a){return depositPlayer(p,a);}
    public EconomyResponse withdrawPlayer(String s,double a){return withdrawPlayer(resolve(s),a);}
    public EconomyResponse withdrawPlayer(String s,String w,double a){return withdrawPlayer(s,a);}
    public EconomyResponse withdrawPlayer(OfflinePlayer p,double a){return change(p,a,-1);}
    public EconomyResponse withdrawPlayer(OfflinePlayer p,String w,double a){return withdrawPlayer(p,a);}
    public List<String> getBanks(){return List.of();}
    public EconomyResponse createBank(String s,String p){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse deleteBank(String s){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse bankBalance(String s){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse bankHas(String s,double a){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse bankWithdraw(String s,double a){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse bankDeposit(String s,double a){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse isBankOwner(String s,String p){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
    public EconomyResponse isBankMember(String s,String p){return new EconomyResponse(0,0,NOT_IMPLEMENTED,"No shared banks");}
}
