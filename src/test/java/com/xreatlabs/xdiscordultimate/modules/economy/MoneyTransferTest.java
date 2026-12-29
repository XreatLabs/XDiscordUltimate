package com.xreatlabs.xdiscordultimate.modules.economy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.xreatlabs.xdiscordultimate.modules.economy.MoneyTransfer.Result.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MoneyTransferTest {

    private static class TestAccount implements MoneyTransfer.Account {
        double balance;
        boolean allowWithdraw = true;
        boolean allowDeposit = true;

        TestAccount(double balance) {
            this.balance = balance;
        }

        @Override
        public double balance() {
            return balance;
        }

        @Override
        public boolean withdraw(double amount) {
            if (allowWithdraw) balance -= amount;
            return allowWithdraw;
        }

        @Override
        public boolean deposit(double amount) {
            if (allowDeposit) balance += amount;
            return allowDeposit;
        }
    }

    private final TestAccount sender = new TestAccount(100);
    private final TestAccount target = new TestAccount(0);

    private void assertBalances(double expectedSender, double expectedTarget) {
        assertEquals(expectedSender, sender.balance, 0.001);
        assertEquals(expectedTarget, target.balance, 0.001);
    }

    @Test
    void movesMoneyAndTakesTax() {
        assertEquals(SUCCESS, MoneyTransfer.transfer(sender, target, 50, 0.1));
        assertBalances(45, 50);
    }

    @Test
    void secondPaymentCannotSpendTheSameMoney() {
        assertEquals(SUCCESS, MoneyTransfer.transfer(sender, target, 100, 0));
        assertEquals(INSUFFICIENT_FUNDS, MoneyTransfer.transfer(sender, target, 100, 0));
        assertBalances(0, 100);
    }

    @Test
    void rejectedWithdrawalPaysNothing() {
        sender.allowWithdraw = false;
        assertEquals(WITHDRAW_FAILED, MoneyTransfer.transfer(sender, target, 50, 0));
        assertBalances(100, 0);
    }

    @Test
    void rejectedDepositRefundsTheSender() {
        target.allowDeposit = false;
        assertEquals(DEPOSIT_FAILED, MoneyTransfer.transfer(sender, target, 50, 0.1));
        assertBalances(100, 0);
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -50, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void rejectsInvalidAmounts(double amount) {
        assertEquals(INVALID_AMOUNT, MoneyTransfer.transfer(sender, target, amount, 0));
        assertBalances(100, 0);
    }

    @Test
    void refusesABrokenBalance() {
        sender.balance = Double.NaN;
        assertEquals(INSUFFICIENT_FUNDS, MoneyTransfer.transfer(sender, target, 50, 0));
        assertEquals(0, target.balance);
    }
}
