package br.com.marketplace.orderservice.domain.model;

import br.com.marketplace.orderservice.domain.model.vo.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void should_be_equal_when_same_amount_and_currency() {
        Money a = Money.ofBRL("10.00");
        Money b = Money.ofBRL(new BigDecimal("10.0"));
        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void should_add_amounts_with_same_currency() {
        Money result = Money.ofBRL("10.00").add(Money.ofBRL("5.50"));
        assertThat(result).isEqualTo(Money.ofBRL("15.50"));
    }

    @Test
    void should_multiply_by_integer_factor() {
        Money result = Money.ofBRL("9.99").multiply(3);
        assertThat(result).isEqualTo(Money.ofBRL("29.97"));
    }

    @Test
    void should_throw_when_adding_different_currencies() {
        Money brl = Money.ofBRL("10.00");
        Money usd = Money.of(new BigDecimal("10.00"), "USD");
        assertThatThrownBy(() -> brl.add(usd))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Currency mismatch");
    }

    @Test
    void should_throw_when_amount_is_negative() {
        assertThatThrownBy(() -> Money.ofBRL("-1.00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be negative");
    }

    @Test
    void should_normalise_scale_to_two_decimal_places() {
        Money money = Money.ofBRL("10.999");
        assertThat(money.amount().scale()).isEqualTo(2);
        assertThat(money.amount()).isEqualByComparingTo("11.00");
    }

    @Test
    void should_identify_zero_and_positive() {
        assertThat(Money.ZERO_BRL.isZero()).isTrue();
        assertThat(Money.ZERO_BRL.isPositive()).isFalse();
        assertThat(Money.ofBRL("0.01").isPositive()).isTrue();
    }
}
