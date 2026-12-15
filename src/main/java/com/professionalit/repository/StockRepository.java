package com.professionalit.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.professionalit.entity.Stock;


@Repository
public interface StockRepository extends JpaRepository<Stock, Long> {
    Optional<Stock> findByStockSymbol(String symbol);
    boolean existsByStockSymbol(String symbol);
}
