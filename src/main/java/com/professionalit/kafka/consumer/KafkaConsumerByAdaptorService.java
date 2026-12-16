
package com.professionalit.kafka.consumer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.professionalit.model.StockQuote;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class KafkaConsumerByAdaptorService {

    private final SimpMessagingTemplate messagingTemplate;

    private final RedisTemplate<String, Object> redisTemplate;

    private final ObjectMapper objectMapper;

    // Redis Keys
    private static final String STOCKS = "STOCKS";

    private static final String TOP_GAINERS =
            "TOP_GAINER_STOCKS";

    private static final String TOP_LOSERS =
            "TOP_LOSER_STOCKS";

    // Dashboard Configuration
    private static final int TOP_STOCKS_LIMIT = 10;

    private static final int MARKET_ROWS_LIMIT = 50;

    /*
     * Kafka -> Redis -> WebSocket -> Angular
     *
     * Consume real-time stock ticks.
     */
    @KafkaListener(
            topics = "stock-topic",
            groupId = "stock-group",
            concurrency = "2"
    )
    public void consume(StockQuote stockQuote) {

        try {

            // 1. Validate incoming stock quote
            validateQuote(stockQuote);

            // 2. Normalize stock symbol
            String symbol = stockQuote.symbol()
                    .trim()
                    .toUpperCase();

            // 3. Calculate daily percentage change
            BigDecimal changePercentage =
                    calculateChangePercentage(
                            stockQuote.price(),
                            stockQuote.previousClose()
                    );

            // 4. Update latest stock quote in Redis Hash
            redisTemplate.opsForHash()
                    .put(STOCKS, symbol, stockQuote);

            // 5. Update Top Gainers and Losers
            updateRanking(
                    symbol,
                    changePercentage.doubleValue()
            );

            // 6. Publish individual live stock update
            messagingTemplate.convertAndSend(
                    "/topic/stocks",
                    stockQuote
            );

            log.debug(
                    "Live stock tick: symbol={}, price={}, change={}%",
                    symbol,
                    stockQuote.price(),
                    changePercentage
            );

        } catch (Exception exception) {

            log.error(
                    "Error processing stock quote: {}",
                    stockQuote,
                    exception
            );

            throw new RuntimeException(
                    "Failed to process stock tick",
                    exception
            );
        }
    }

    /*
     * Update Redis Sorted Sets.
     *
     * Positive percentage -> Gainers
     * Negative percentage -> Losers
     * Zero percentage -> Remove from both
     */
    private void updateRanking(String symbol, double score) {

        if (symbol == null || symbol.isBlank()
                || !Double.isFinite(score)) {

            throw new IllegalArgumentException(
                    "Invalid stock symbol or ranking score"
            );
        }

        if (score > 0) {

            redisTemplate.opsForZSet()
                    .remove(TOP_LOSERS, symbol);

            redisTemplate.opsForZSet()
                    .add(TOP_GAINERS, symbol, score);

        } else if (score < 0) {

            redisTemplate.opsForZSet()
                    .remove(TOP_GAINERS, symbol);

            redisTemplate.opsForZSet()
                    .add(TOP_LOSERS, symbol, score);

        } else {

            redisTemplate.opsForZSet()
                    .remove(TOP_GAINERS, symbol);

            redisTemplate.opsForZSet()
                    .remove(TOP_LOSERS, symbol);
        }
    }

    /*
     * Retrieve latest stock quotes from Redis.
     */
    private List<StockQuote> toQuotes(Set<Object> symbols) {

        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }

        return symbols.stream()

                .map(symbol ->
                        redisTemplate.opsForHash()
                                .get(STOCKS, symbol)
                )

                .filter(Objects::nonNull)

                .map(value ->
                        objectMapper.convertValue(
                                value,
                                StockQuote.class
                        )
                )

                .filter(quote ->
                        quote.symbol() != null
                        && quote.price() != null
                        && quote.previousClose() != null
                )

                .toList();
    }

    /*
     * Retrieve up to 50 latest stock records.
     */
    private List<StockQuote> getMarketStocks() {

        List<Object> stockValues =
                redisTemplate.opsForHash()
                        .values(STOCKS);

        if (stockValues == null || stockValues.isEmpty()) {
            return List.of();
        }

        return stockValues.stream()
                .filter(Objects::nonNull)
                .map(value ->
                        objectMapper.convertValue(
                                value,
                                StockQuote.class
                        )
                )
                .filter(quote ->
                        quote.symbol() != null
                        && quote.price() != null
                        && quote.previousClose() != null
                )
                // Stable alphabetical display order
                .sorted((a, b) ->
                        a.symbol().compareToIgnoreCase(b.symbol())
                )
                .limit(MARKET_ROWS_LIMIT)
                .toList();
    }

    /*
     * Calculate daily stock price change percentage.
     */
    private BigDecimal calculateChangePercentage(
            BigDecimal currentPrice,
            BigDecimal previousClose) {

        return currentPrice.subtract(previousClose)

                .divide(
                        previousClose,
                        8,
                        RoundingMode.HALF_UP
                )

                .multiply(BigDecimal.valueOf(100))

                .setScale(
                        4,
                        RoundingMode.HALF_UP
                );
    }

    /*
     * Validate incoming stock quote.
     */
    private void validateQuote(StockQuote quote) {

        if (quote == null
                || quote.symbol() == null
                || quote.symbol().isBlank()
                || quote.price() == null
                || quote.previousClose() == null
                || quote.previousClose()
                        .compareTo(BigDecimal.ZERO) <= 0
                || quote.price()
                        .compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalArgumentException(
                    "Invalid stock quote received from Kafka"
            );
        }
    }

    /*
     * Publish market dashboard data every second.
     *
     * Top 10 Gainers
     * Top 10 Losers
     * Up to 50 Market Stocks
     */
    @Scheduled(fixedRate = 1000)
    public void publishMarketRankings() {

        try {

            // 1. Top 10 Gainers
            // Highest positive percentage first
            Set<Object> gainers =
                    redisTemplate.opsForZSet()
                            .reverseRange(
                                    TOP_GAINERS,
                                    0,
                                    TOP_STOCKS_LIMIT - 1
                            );

            // 2. Top 10 Losers
            // Most negative percentage first
            Set<Object> losers =
                    redisTemplate.opsForZSet()
                            .range(
                                    TOP_LOSERS,
                                    0,
                                    TOP_STOCKS_LIMIT - 1
                            );

            // 3. Convert ranking symbols into stock quotes
            List<StockQuote> topGainers =
                    toQuotes(gainers);

            List<StockQuote> topLosers =
                    toQuotes(losers);

            // 4. Retrieve up to 50 market stocks
            List<StockQuote> marketStocks =
                    getMarketStocks();

            // 5. Publish Top 10 Gainers
            messagingTemplate.convertAndSend(
                    "/topic/top-gainers",
                    topGainers
            );

            // 6. Publish Top 10 Losers
            messagingTemplate.convertAndSend(
                    "/topic/top-losers",
                    topLosers
            );

            // 7. Publish 50 market stock rows
            messagingTemplate.convertAndSend(
                    "/topic/market-stocks",
                    marketStocks
            );

            log.info(
                    "Market dashboard updated: "
                    + "gainers={}, losers={}, marketStocks={}",
                    topGainers.size(),
                    topLosers.size(),
                    marketStocks.size()
            );

        } catch (Exception exception) {

            log.error(
                    "Error publishing market dashboard",
                    exception
            );
        }
    }
}
