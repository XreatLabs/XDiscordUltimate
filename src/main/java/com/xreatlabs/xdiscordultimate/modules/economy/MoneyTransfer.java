package com.xreatlabs.xdiscordultimate.modules.economy;

/**
 * Moves money between two accounts without creating or losing any when a step fails.
 */
final class MoneyTransfer {

    enum Result {
        SUCCESS,
        INVALID_AMOUNT,
        INSUFFICIENT_FUNDS,
        WITHDRAW_FAILED,
        DEPOSIT_FAILED,
        /** The deposit failed and the sender could not be refunded either. */
        REFUND_FAILED
    }

    interface Account {
        double balance();

        boolean withdraw(double amount);

        boolean deposit(double amount);
    }

    private MoneyTransfer() {
    }

    static boolean isValidAmount(double amount) {
        return Double.isFinite(amount) && amount > 0;
    }

    static Result transfer(Account sender, Account target, double amount, double taxRate) {
        double cost = amount + amount * taxRate;
        if (!isValidAmount(amount) || !Double.isFinite(cost) || cost < amount) {
            return Result.INVALID_AMOUNT;
        }
        // Written this way round so that a NaN balance is refused too
        if (!(sender.balance() >= cost)) {
            return Result.INSUFFICIENT_FUNDS;
        }
        if (!sender.withdraw(cost)) {
            return Result.WITHDRAW_FAILED;
        }
        if (!target.deposit(amount)) {
            return sender.deposit(cost) ? Result.DEPOSIT_FAILED : Result.REFUND_FAILED;
        }
        return Result.SUCCESS;
    }
}
