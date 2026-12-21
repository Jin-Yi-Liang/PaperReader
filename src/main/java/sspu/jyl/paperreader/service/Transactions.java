package sspu.jyl.paperreader.service;

import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public record Transactions(TransactionTemplate template) {
  public <T> T atomic(Supplier<T> operation) {
    return template.execute(status -> operation.get());
  }
}
