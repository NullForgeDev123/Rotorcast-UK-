package uk.rotorcast.app;

import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class ForecastService {
    static class Place {
        final String name,region;
        final double lat,lon;
        Place(String name,String region,double lat,double lon) {
            this.name=name;this.region=region;
            this.lat=Math.round(lat*100)/100d;this.lon=Math.round(lon*100)/100d;
        }
        static boolean withinArea(double lat,double lon) {
            return lat>=49.8 && lat<=60.94 && lon>=-8.7 && lon<=1.9;
        }
        String label(){return region.isEmpty()||region.equals(name) ? name : name+" · "+region;}
    }
    static class Problem extends IOException {
        Problem(String text){super(text);}
    }
    private static JSONObject get(String url) throws IOException,JSONException {
        for(int attempt=0;;attempt++){
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
            c.setConnectTimeout(4500);c.setReadTimeout(10500);c.setUseCaches(false);
            if(attempt>0)c.setRequestProperty("Connection","close");
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent","RotorcastUK/2.0 Android");
            try {
                int status=c.getResponseCode();
                if(status==404 && url.contains("api.postcodes.io")) throw new Problem("Postcode not found. Try a UK town instead.");
                if(status==429)throw new Problem("Weather service busy. Try again in a few minutes.");
                if(status>=500 && attempt==0)continue;
                if(status!=200)throw new IOException("Service unavailable");
                try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;
                    while((n=in.read(buf))!=-1){
                        if(out.size()+n>1500000 || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        out.write(buf,0,n);
                    }
                    return new JSONObject(out.toString("UTF-8"));
                }
            } catch(SocketTimeoutException | SocketException | EOFException e) {
                if(attempt>0 || Thread.currentThread().isInterrupted())throw e;
            } finally {c.disconnect();}
        }
    }
    static List<Place> find(String term) throws Exception {
        String code=term.toUpperCase(Locale.UK).replaceAll("\\s+","");
        if(code.matches("[A-Z]{1,2}[0-9][A-Z0-9]?[0-9][A-Z]{2}|GIR0AA")){
            JSONObject o=get("https://api.postcodes.io/postcodes/"+code).getJSONObject("result");
            double lat=o.getDouble("latitude"),lon=o.getDouble("longitude");
            if(!Place.withinArea(lat,lon))throw new Problem("No UK coordinates found. Search for a town.");
            return Collections.singletonList(new Place(code.substring(0,code.length()-3)+" "+code.substring(code.length()-3),
                o.isNull("admin_district")?"United Kingdom":o.optString("admin_district"),lat,lon));
        }
        if(term.length()<2 || term.matches(".*[0-9].*"))
            throw new Problem("Enter a town name or a full UK postcode.");
        JSONObject loc=get("https://geocoding-api.open-meteo.com/v1/search?countryCode=GB&count=20&language=en&name="+URLEncoder.encode(term,"UTF-8"));
        JSONArray list=loc.optJSONArray("results");List<Place> places=new ArrayList<>();
        for(int i=0;list!=null && i<list.length() && places.size()<8;i++){
            JSONObject o=list.getJSONObject(i);
            if(!"GB".equals(o.optString("country_code")) || !o.optString("feature_code").startsWith("PPL"))continue;
            String name=o.getString("name"),county=o.optString("admin2"),country=o.optString("admin1");
            String area=county.isEmpty()||county.equals(name)||county.equals(country)?country:county+", "+country;
            double lat=o.getDouble("latitude"),lon=o.getDouble("longitude");
            if(Place.withinArea(lat,lon))places.add(new Place(name,area,lat,lon));
        }
        if(places.isEmpty())throw new Problem("No matching UK towns. Try a nearby town or a full postcode.");
        return places;
    }
    static Weather forecast(Place p, ExecutorService extra) throws Exception {
        String base="https://api.open-meteo.com/v1/forecast?latitude="+p.lat+"&longitude="+p.lon+
                "&wind_speed_unit=mph&timezone=GMT&timeformat=unixtime&past_days=1";
        Future<JSONObject> other=extra.submit(()->get(base+"&forecast_days=7&models=ukmo_seamless&hourly="+Weather.SECONDARY));
        try {
            JSONObject primary=get(base+"&forecast_days=9&daily=sunrise,sunset&hourly="+Weather.PRIMARY);
            JSONObject check=null;
            try {check=other.get(2500,TimeUnit.MILLISECONDS);}
            catch(TimeoutException | ExecutionException ignored){} // Keep Best Match available if the UK run lags.
            Weather result=new Weather(primary,check);
            if(result.days.isEmpty())throw new Problem("No complete forecast. Try again later.");
            return result;
        }finally{other.cancel(true);}
    }
}
