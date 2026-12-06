package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;
import com.coinfolio.portfolio.domain.*;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.CRC32;
import org.json.JSONObject;

/** Rebuildable daily USD quotes, private per account and source. Never part of a portfolio archive. */
public final class HistoricalQuoteCache {
    private final AtomicFile file;
    public final String provider;

    public HistoricalQuoteCache(File directory,String account,String provider) {
        if (!account.matches("[a-f0-9]{64}") || !("coingecko".equals(provider)||"coinbase".equals(provider)))
            throw new IllegalArgumentException("Некорректный кэш котировок");
        this.provider=provider;
        file=new AtomicFile(new File(directory,"daily-quotes-"+account+"-"+provider));
    }

    public HistoricalPriceClient.Result read() throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(file.openRead()))) {
            if(in.readInt()!=1)throw new IOException("Версия кэша");
            long at=in.readLong(),checksum=in.readLong();
            int size=in.readInt();
            if(at<=0||size<=0||size>HistoricalPriceClient.MAX_BYTES)throw new IOException("Формат кэша");
            byte[] bytes=new byte[size];
            in.readFully(bytes);
            CRC32 crc=new CRC32();crc.update(bytes);
            if(in.read()!=-1||crc.getValue()!=checksum)throw new IOException("Повреждение кэша");
            HistoricalPriceClient.Result result =
                HistoricalPriceClient.parsePriceFile(new String(bytes, StandardCharsets.UTF_8));
            return new HistoricalPriceClient.Result(
                result.prices, provider, at, result.failures, result.completed, result.total);
        }
    }

    public void write(Map<String,Map<String,Double>> prices,long at) throws Exception {
        if(prices.isEmpty()||at<=0)return;
        byte[] bytes=new JSONObject().put("version",1).put("currency","usd")
                .put("convention","utc-next-midnight").put("prices",new JSONObject(prices))
                .toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>HistoricalPriceClient.MAX_BYTES)return;
        FileOutputStream stream=file.startWrite();
        try {
            CRC32 crc=new CRC32();crc.update(bytes);
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(stream));
            out.writeInt(1);out.writeLong(at);out.writeLong(crc.getValue());out.writeInt(bytes.length);
            out.write(bytes);out.flush();file.finishWrite(stream);
        } catch(Exception failure) {file.failWrite(stream);throw failure;}
    }
}
