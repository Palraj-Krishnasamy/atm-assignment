# ATM - Spring Boot + React

A retail banking ATM simulation with Spring Boot, React and an in-memory H2 database.

## Requirements

- Java 21+
- Maven 3.9+ (or `mvn` available in PATH)
- Node.js 20.19+ or Node.js 22.12+
- npm
- curl

## Run

From the project root:

```bash
./start.sh
```

Then open `http://localhost:5173`.

`start.sh` starts both Spring Boot and Vite and keeps the processes alive. H2 uses `create-drop`, so every fresh application run starts with an empty database.

## Build / validate before submission

Use the separate build script:

```bash
./build.sh
```

It runs the Maven test/package build and the React production build, and prints the exact failing stage if something goes wrong.

## Customer registration and authentication

1. Select **New Customer**.
2. Enter the customer's name.
3. Enter a 4-digit PIN manually.
4. Confirm the PIN.
5. The backend generates a unique 6-digit Customer ID.
6. Save the Customer ID and PIN.
7. Login with Customer ID + PIN.

PINs are stored as BCrypt hashes, never as plain text.

The application creates a lightweight in-memory session after successful login. The session disappears when the application stops, which is consistent with the clean-start requirement.

## Transactions

- Deposit
- Withdraw
- Transfer by target Customer ID
- Transaction history in a descending-date grid
- CSV export for the displayed transaction history
- Outstanding debts / IOUs
- Withdrawals over balance are blocked
- Buttons are disabled while a transaction is processing to prevent double-click submissions
- Transfers may create an IOU when the sender does not have enough balance
- Deposits automatically settle the customer's oldest outstanding debts first
- An opposite debt is settled before a new debt is created

## H2

H2 is intentionally in-memory:

```text
jdbc:h2:mem:atmdb
```

The database contains customer registrations, balances, debts and transaction history while the application is running. It is destroyed when the application stops.

## API

- `GET /api/health`
- `POST /api/register`
- `POST /api/login`
- `POST /api/logout`
- `GET /api/state`
- `POST /api/deposit`
- `POST /api/withdraw`
- `POST /api/transfer`
- `GET /api/transactions`

Transaction endpoints require the `X-ATM-Session` header returned by login.

## Design decisions

- `BigDecimal` is used for monetary calculations.
- Customer ID is a generated 6-digit identifier; database identity is not exposed as the banking identifier.
- PINs are BCrypt hashed.
- Session state is intentionally in memory; persistent authentication is unnecessary for this simulation and would conflict with the clean-start requirement.
- H2 provides real relational persistence during a run without carrying state into the next invocation.
- Transfer debt behavior follows the assignment example: available funds are transferred first and any shortfall becomes an IOU.


## Technical documentation

See `TECHNICAL_DOCUMENTATION.md` for the architecture flow, software prerequisites and official download links, implemented requirements, API contracts with sample requests/responses, run instructions, and test-case coverage.

## Transaction history

The transaction history is stored in the H2 `transactions` table during the application run. The backend query returns the latest 20 transactions for the logged-in customer ordered by `createdAt DESC`. The React UI renders these records in a grid/table and provides an **Export CSV** button for the displayed records.

No existing ATM transaction or debt behavior was changed to add the history grid/export.


## Security note

The project includes an explicit Spring Security configuration. HTTP Basic and form login are disabled so the browser does not show a username/password authentication popup. Customer authentication uses Customer Name + Customer ID + PIN through the React UI and `/api/login`; PINs are BCrypt-hashed. The existing service-level Customer ID + PIN authentication method is retained for compatibility. Existing ATM business logic is unchanged.
