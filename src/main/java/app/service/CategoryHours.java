package app.service;

import app.domain.CategoryId;
import java.time.Duration;

/** @param categoryId null for uncategorized tasks */
public record CategoryHours(CategoryId categoryId, String name, String color, Duration tracked) {
}
