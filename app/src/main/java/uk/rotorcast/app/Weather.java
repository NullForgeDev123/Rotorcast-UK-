package uk.rotorcast.app;

import org.json.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Weather {
    static final ZoneId UK = ZoneId.of("Europe/London");
    static final String[] NAMES = {"DJI Mini 1", "DJI Mini 4 Pro", "DJI Mini 5 Pro",
            "DJI Air 3S", "DJI Neo", "DJI Avata 2", "Other drone"};
    // DJI wind resistance in m/s. Conservative planning cap is about two thirds of the rating.
    static final double[] RATING = {8, 10.7, 12, 12, 8, 10.7, 0};
    static final int[] CAP = {12, 16, 18, 18, 12, 16, 0};
    static final String[] SPECS = {"mavic-mini","mini-4-pro","mini-5-pro","air-3s","neo","avata-2"};
    static final String WIND="wind_speed_10m", GUST="wind_gusts_10m", HIGH="wind_speed_80m",
            RAIN="precipitation", POP="precipitation_probability", TEMP="temperature_2m",
            CODE="weather_code", VIS="visibility", DIR="wind_direction_10m";
    static final String PRIMARY=String.join(",",WIND,GUST,HIGH,TEMP,POP,RAIN,CODE,VIS,DIR);
    static final String SECONDARY=String.join(",",WIND,GUST,RAIN);
    static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.UK).withZone(UK);
    static String clock(long t){return CLOCK.format(Instant.ofEpochSecond(t));}
    static LocalDate date(long t){return Instant.ofEpochSecond(t).atZone(UK).toLocalDate();}
    static String speed(double n){return Double.isFinite(n) ? String.valueOf((int)Math.ceil(n)) : "–";}
    static String num(double n,String suffix){return Double.isFinite(n) ? Math.round(n)+suffix : "–";}
    static String direction(double d){
        return !Double.isFinite(d)||d<0||d>360 ? "" : new String[]{"N","NE","E","SE","S","SW","W","NW"}[(int)Math.round(d/45)%8];
    }
    static String sky(int c){
        switch(c) {
            case 0:return "Clear";
            case 1:return "Mostly clear";
            case 2:return "Partly cloudy";
            case 3:return "Overcast";
            case 45:case 48:return "Fog";
            case 51:case 53:case 55:return "Drizzle";
            case 56:case 57:case 66:case 67:return "Freezing rain";
            case 61:case 63:return "Rain";
            case 65:return "Heavy rain";
            case 71:case 73:case 75:case 77:case 85:case 86:return "Snow";
            case 80:case 81:case 82:return "Showers";
            case 95:case 96:case 99:return "Thunderstorms";
            default:return "Unknown";
        }
    }
    static class Hour {
        long t;
        double wind, gust, high, temp, tempEnd, rain, chance, visibility, direction;
        int code;
        boolean storm, light, tested, known, disagrees;
        String reason(int model,long now){
            if (t<now) return "Hour already started";
            if (!light) return "Outside full daylight hours";
            if (!known) return "Missing forecast data";
            if (storm) return "Thunderstorm risk";
            if (model<0 || model>=CAP.length || CAP[model]==0) return "No drone rating";
            int cap=CAP[model];
            if (gust>cap) return "Strong gusts";
            if (high>cap) return "Strong wind at 80 m";
            if (wind>cap) return "Strong wind at 10 m";
            if (visibility<5000 || code==45 || code==48) return "Poor visibility";
            if (rain>0 || code>=51) return code>=51 ? sky(code) : "Precipitation";
            if (chance>=20) return "Rain or snow risk";
            if (Math.min(temp,tempEnd)<(model==0?0:-10) || Math.max(temp,tempEnd)>40) return "Outside temperature range";
            if (disagrees) return "Wind forecasts differ";
            return "";
        }
    }
    static class Day {
        final List<Hour> rows=new ArrayList<>();
        long rise, set;
        boolean complete(LocalDate d){
            return rows.size()==Duration.between(d.atStartOfDay(UK),d.plusDays(1).atStartOfDay(UK)).toHours()
                    && rise>0 && set>rise && rows.get(0).t==d.atStartOfDay(UK).toEpochSecond();
        }
        List<Hour> best(int model,long now){
            int best=0,len=0,start=0;
            double peak=0,winning=Double.MAX_VALUE;
            for(int i=0;i<rows.size();i++){
                Hour h=rows.get(i);
                if (!h.reason(model,now).isEmpty()){len=0;peak=0;continue;}
                peak=Math.max(peak,h.gust);
                len++;
                if(len>best || (len==best && peak<winning)){start=i-len+1;best=len;winning=peak;}
            }
            return rows.subList(start,start+best);
        }
    }
    final Map<LocalDate,Day> days=new HashMap<>();
    static double number(JSONObject h,String key,int i){
        JSONArray a=h.optJSONArray(key);
        return a==null || i<0 || i>=a.length() || a.isNull(i) ? Double.NaN : a.optDouble(i,Double.NaN);
    }
    static boolean mph(JSONObject u,String k){return u!=null && ("mp/h".equals(u.optString(k))||"mph".equals(u.optString(k)));}
    static boolean valid(double... a){for(double v:a) if(!Double.isFinite(v)||v<0)return false;return true;}
    static double max(JSONObject h,String key,int i){return Math.max(number(h,key,i),number(h,key,i+1));}

    Weather(JSONObject data,JSONObject check) throws JSONException {
        JSONObject units=data.getJSONObject("hourly_units"), h=data.getJSONObject("hourly");
        if(!mph(units,WIND)||!mph(units,HIGH)||!mph(units,GUST)||!"m".equals(units.optString(VIS))
                ||!"°C".equals(units.optString(TEMP))||!"mm".equals(units.optString(RAIN))||!"%".equals(units.optString(POP)))
            throw new JSONException("Unexpected forecast units");
        JSONObject daily=data.getJSONObject("daily");
        JSONArray rise=daily.getJSONArray("sunrise"),set=daily.getJSONArray("sunset");
        for(int i=0;i<rise.length();i++){
            long r=rise.optLong(i),s=set.optLong(i);
            if(r<=0||r>=s||!date(r).equals(date(s)))continue;
            Day d=new Day();d.rise=r;d.set=s;days.put(date(r),d);
        }
        Map<Long,Integer> lookup=new HashMap<>();
        JSONObject met=check==null ? null : check.optJSONObject("hourly");
        JSONObject u=check==null ? null : check.optJSONObject("hourly_units");
        if(met!=null && mph(u,WIND) && mph(u,GUST) && "mm".equals(u.optString(RAIN))){
            JSONArray times=met.optJSONArray("time");
            if(times!=null)for(int j=1;j<times.length();j++)
                if(times.optLong(j)-times.optLong(j-1)==3600)lookup.put(times.optLong(j),j);
        }
        JSONArray ts=h.getJSONArray("time");
        for(int i=0;i+1<ts.length();i++){
            int j=i+1;
            Hour x=new Hour(); x.t=ts.getLong(i);
            if(ts.getLong(j)-x.t!=3600)throw new JSONException("Missing hour");
            Day d=days.get(date(x.t)); if(d==null)continue;
            x.light=x.t>=d.rise && x.t+3600<=d.set;
            // Gusts and precipitation are measured over the preceding hour. Instantaneous fields use both ends.
            x.wind=max(h,WIND,i);x.high=max(h,HIGH,i);x.gust=number(h,GUST,j);
            x.temp=number(h,TEMP,i);x.tempEnd=number(h,TEMP,j);
            x.rain=number(h,RAIN,j);x.chance=number(h,POP,j);
            x.visibility=Math.min(number(h,VIS,i),number(h,VIS,j));x.direction=number(h,DIR,i);
            int a=(int)number(h,CODE,i),b=(int)number(h,CODE,j);
            x.code=(a==45||a==48) && b<45 ? a : b;
            for(int k=i-1;k<=j+1;k++) if(number(h,CODE,k)>=95)x.storm=true;
            x.known=valid(x.wind,x.high,x.gust,x.rain,x.chance,x.visibility) && x.chance<=100
                    && Double.isFinite(x.temp) && Double.isFinite(x.tempEnd) && valid(number(h,CODE,i),number(h,CODE,j))
                    && !sky(a).equals("Unknown") && !sky(b).equals("Unknown");
            Integer p=lookup.get(x.t+3600);
            if(p!=null){
                double w=max(met,WIND,p-1),g=number(met,GUST,p),r=number(met,RAIN,p);
                if(valid(w,g,r)){
                    x.tested=true;x.disagrees=Math.abs(x.gust-g)>=6||Math.abs(x.wind-w)>=6;
                    x.wind=Math.max(w,x.wind);x.gust=Math.max(g,x.gust);x.rain=Math.max(r,x.rain);
                }
            }
            d.rows.add(x);
        }
    }
}
