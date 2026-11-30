package cz.cvut.fel.pvj.nejedly.monopoly.controller;

import com.github.cliftonlabs.json_simple.JsonException;
import cz.cvut.fel.pvj.nejedly.monopoly.model.GameModel;
import cz.cvut.fel.pvj.nejedly.monopoly.model.board.Board;
import cz.cvut.fel.pvj.nejedly.monopoly.model.board.squares.Cards;
import cz.cvut.fel.pvj.nejedly.monopoly.model.board.squares.GoToJail;
import cz.cvut.fel.pvj.nejedly.monopoly.model.board.squares.Ownable;
import cz.cvut.fel.pvj.nejedly.monopoly.model.board.squares.Property;
import cz.cvut.fel.pvj.nejedly.monopoly.model.board.squares.Square;
import cz.cvut.fel.pvj.nejedly.monopoly.model.die.Die;
import cz.cvut.fel.pvj.nejedly.monopoly.model.decks.cards.Card;
import cz.cvut.fel.pvj.nejedly.monopoly.model.decks.cards.CardType;
import cz.cvut.fel.pvj.nejedly.monopoly.model.decks.cards.MoveToCard;
import cz.cvut.fel.pvj.nejedly.monopoly.model.decks.cards.NearestSquareCard;
import cz.cvut.fel.pvj.nejedly.monopoly.model.player.Player;
import cz.cvut.fel.pvj.nejedly.monopoly.view.GameView;
import cz.cvut.fel.pvj.nejedly.monopoly.view.MenuView;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.FileNotFoundException;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GameControllerTest {

    private GameController controller;
    private GameModel gameModel;
    private GameView gameView;
    private Player player;
    private EventHandler<ActionEvent> sellAction;

    @BeforeAll
    static void startJavaFxToolkit() {
        CountDownLatch startup = new CountDownLatch(1);
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                startup.countDown();
            });
        } catch (IllegalStateException alreadyStarted) {
            return;
        }

        try {
            if (!startup.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("JavaFX toolkit did not start");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    // Each edge of the board maps to their sprite coordinates.
    @Test
    void calculatesCoordinatesAroundBoard() {
        GameController controller = new GameController();
        int[][] expectedCoordinates = {
            {785, 785}, {677, 785}, {133, 785},
            {25, 785}, {25, 677}, {25, 133},
            {25, 25}, {133, 25}, {677, 25},
            {785, 25}, {785, 133}, {785, 677}
        };
        int[] positions = {0, 1, 9, 10, 11, 19, 20, 21, 29, 30, 31, 39};

        for (int i = 0; i < positions.length; i++) {
            assertArrayEquals(expectedCoordinates[i], controller.calculateSpritePositionOnBoard(positions[i]));
        }
    }

    // Positions outside the board are failed.
    @Test
    void rejectsInvalidBoardPositions() {
        GameController controller = new GameController();

        assertThrows(RuntimeException.class, () -> controller.calculateSpritePositionOnBoard(-1));
        assertThrows(RuntimeException.class, () -> controller.calculateSpritePositionOnBoard(40));
    }

        // We need to mock model/view being used for setting up the controller.
    // (+ setup player, board, & die for testing)
    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        gameModel = mock(GameModel.class);
        player = new Player("Test", "boot.png");
        when(gameModel.getActivePlayer()).thenReturn(player);
        when(gameModel.getBoard()).thenReturn(new Board());
        when(gameModel.steppedOnOwnable(any(Ownable.class), any(Player.class))).thenReturn(true);
        when(gameModel.getDie()).thenReturn(new Die() {
            @Override
            public int roll() {
                return 1;
            }

            @Override
            public boolean isDoubles() {
                return false;
            }
        });

        gameView = mock(GameView.class);
        when(gameView.getRollButton()).thenReturn(new Button());
        when(gameView.getEndTurnButton()).thenReturn(new Button());
        HashMap<String, ImageView> sprites = new HashMap<>();
        sprites.put(player.getName(), new ImageView());
        when(gameView.getSprites()).thenReturn(sprites);

        controller = new GameController();
        Field modelField = GameController.class.getDeclaredField("gameModel");
        modelField.setAccessible(true);
        modelField.set(controller, gameModel);
        Field viewField = GameController.class.getDeclaredField("gameView");
        viewField.setAccessible(true);
        viewField.set(controller, gameView);
    }

    // Rolling the dice moves the player & disables roll button (until it's done)
    @Test
    void rollingMovesPlayer() throws InterruptedException {
        Button rollButton = gameView.getRollButton();
        CountDownLatch animationFinished = new CountDownLatch(1);
        rollButton.disableProperty().addListener((property, wasDisabled, isDisabled) -> {
            if (wasDisabled && !isDisabled) {
                Platform.runLater(animationFinished::countDown);
            }
        });

        controller.rollButtonPressed();

        assertTrue(animationFinished.await(2, TimeUnit.SECONDS));
        assertEquals(1, player.getBoardPosition().get());
        assertTrue(rollButton.isDisabled());
    }

    // Keep moving the player if they roll doubles + keep the roll button enabled.
    @Test
    void movePlayerOnDoublesKeepsRollEnabled() throws ReflectiveOperationException, InterruptedException {
        when(gameModel.getDie()).thenReturn(new Die() {
            @Override
            public boolean isDoubles() {
                return true;
            }
        });
        Button rollButton = gameView.getRollButton();
        CountDownLatch animationFinished = new CountDownLatch(1);
        rollButton.disableProperty().addListener((property, wasDisabled, isDisabled) -> {
            if (wasDisabled && !isDisabled) Platform.runLater(animationFinished::countDown);
        });

        var movePlayer = GameController.class.getDeclaredMethod("movePlayer", int.class);
        movePlayer.setAccessible(true);
        movePlayer.invoke(controller, 1);

        assertTrue(animationFinished.await(2, TimeUnit.SECONDS));
        assertEquals(1, player.getBoardPosition().get());
        assertFalse(rollButton.isDisabled());
    }

    // Jailed player can't roll regular dice (unless they roll doubles).
    @Test
    void rollingNoDoublesInJailDisablesRollButton() {
        player.setInJail(true);
        Button rollButton = gameView.getRollButton();

        controller.rollButtonPressed();

        assertTrue(rollButton.isDisabled());
        assertEquals(0, player.getBoardPosition().get());
    }

    // Rolling doubles frees the jailed player and continues real movement.
    @Test
    void rollingDoublesFreesJailedPlayer() {
        player.setInJail(true);
        when(gameModel.getDie()).thenReturn(new Die() {
            @Override
            public int roll() {
                return 1;
            }

            @Override
            public boolean isDoubles() {
                return true;
            }
        });
        try (var ignored = mockConstruction(Alert.class)) {
            controller.rollButtonPressed();
        }

        assertFalse(player.isInJail().get());
        assertEquals(1, player.getBoardPosition().get());
    }

    // Purchasing a property adds for the persons owned squares.
    @Test
    void purchasePropertyAtPosition() {
        player.advancePositionBy(1);

        controller.purchasePropertyButtonPressed();
        assertEquals(1, player.getOwnedSquares().size());
    }

    // Attempting to buy an unpurchasable square displays an error.
    @Test
    void failedPurchaseDisplayError() {
        try (var alerts = mockConstruction(Alert.class)) {
            controller.purchasePropertyButtonPressed();
            assertEquals(1, alerts.constructed().size());
        }
    }

    // Sell dialog only shows for the current player.
    @Test
    void sellPropertyDisplayDialog() {
        controller.sellPropertyButtonPressed();
        verify(gameView).showSellPropertyDialog(any(), any());
    }

    // Both selected/empty sell actions will close the dialog window.
    @Test
    void sellingSelectionClosesDialog() {
        player.advancePositionBy(1);
        Ownable property = (Ownable) gameModel.getBoard().getBoardSquares()[1];
        player.purchaseSquare((Square) property);

        Scene scene = mock(Scene.class);
        Stage stage = mock(Stage.class);
        when(scene.getWindow()).thenReturn(stage);
        doAnswer(invocation -> {
            ComboBox<Ownable> comboBox = invocation.getArgument(0);
            comboBox.setValue(property);
            sellAction.handle(new ActionEvent());
            comboBox.setValue(null);
            sellAction.handle(new ActionEvent());
            return null;
        }).when(gameView).showSellPropertyDialog(any(), any());

        try (var ignored = mockConstruction(Button.class, (button, context) -> {
            when(button.getScene()).thenReturn(scene);
            doAnswer(invocation -> {
                sellAction = invocation.getArgument(0);
                return null;
            }).when(button).setOnAction(any());
        })) {
            controller.sellPropertyButtonPressed();
        }

        assertFalse(player.getOwnedSquares().contains(property));
        verify(stage, times(2)).close();
    }

    @Test
    void showsMenuAndStartsNewGame() {
        Scene menuScene = mock(Scene.class);
        Scene gameScene = mock(Scene.class);
        try (var stages = mockConstruction(Stage.class);
             var menus = mockConstruction(MenuView.class,
                     (menu, context) -> when(menu.getScene()).thenReturn(menuScene));
             var views = mockConstruction(GameView.class, (view, context) -> {
                 GameModel startedGame = (GameModel) context.arguments().get(0);
                 assertEquals(2, startedGame.getPlayers().size());
                 when(view.getScene()).thenReturn(gameScene);
             })) {
            controller.initialize();

            Stage stage = stages.constructed().get(0);
            when(menuScene.getWindow()).thenReturn(stage);
            verify(menus.constructed().get(0)).init();
            verify(stage).setTitle("Monopoly");
            verify(stage).setResizable(false);
            verify(stage).setScene(menuScene);
            verify(stage).show();

            controller.startNewGameButtonPressed(menuScene, 2);

            verify(views.constructed().get(0)).init();
            verify(stage).setScene(gameScene);
            verify(stage, times(2)).show();
        }
    }

    @Test
    void endingTurnAdvancesToNextPlayerAndEnablesRolling() {
        gameView.getRollButton().setDisable(true);

        controller.endTurnButtonPressed(null);

        verify(gameModel).setNextPlayerAsActive();
        assertFalse(gameView.getRollButton().isDisabled());
    }

    @Test
    void savesGameAndReturnsToMenu() throws ReflectiveOperationException {
        MenuView menu = mock(MenuView.class);
        Scene menuScene = mock(Scene.class);
        Scene gameScene = mock(Scene.class);
        Stage stage = mock(Stage.class);
        when(menu.getScene()).thenReturn(menuScene);
        when(gameScene.getWindow()).thenReturn(stage);
        Field menuField = GameController.class.getDeclaredField("menuView");
        menuField.setAccessible(true);
        menuField.set(controller, menu);

        controller.saveGameButtonPressed(gameScene);

        verify(gameModel).save();
        verify(stage).setScene(menuScene);
        verify(stage).show();
    }

    @Test
    void displaysLoadedGame() {
        Scene menuScene = mock(Scene.class);
        Scene gameScene = mock(Scene.class);
        Stage stage = mock(Stage.class);
        when(menuScene.getWindow()).thenReturn(stage);
        try (var models = mockStatic(GameModel.class);
             var views = mockConstruction(GameView.class, (view, context) -> {
                 assertSame(gameModel, context.arguments().get(0));
                 when(view.getScene()).thenReturn(gameScene);
             })) {
            models.when(GameModel::load).thenReturn(gameModel);

            controller.loadGameButtonPressed(menuScene);

            verify(views.constructed().get(0)).init();
            verify(stage).setScene(gameScene);
            verify(stage).show();
        }
    }

    @Test
    void reportsMissingSavedGame() {
        assertLoadFailure(new FileNotFoundException("saved-game.json"), "File not found.");
    }

    @Test
    void reportsMalformedSavedGame() {
        assertLoadFailure(mock(JsonException.class), "Parsing JSON error.");
    }

    private void assertLoadFailure(Exception cause, String message) {
        try (var models = mockStatic(GameModel.class);
             var alerts = mockConstruction(Alert.class,
                     (alert, context) -> assertEquals(message, context.arguments().get(1)))) {
            models.when(GameModel::load).thenThrow(cause);

            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> controller.loadGameButtonPressed(null));

            assertSame(cause, failure.getCause());
            verify(alerts.constructed().get(0)).showAndWait();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void movementCardMovesPlayerToDestination(boolean findNearestSquare) throws Exception {
        Square[] squares = gameModel.getBoard().getBoardSquares();
        player.advancePositionBy(2);
        Card card = findNearestSquare
                ? new NearestSquareCard(CardType.COMMUNITY_CHEST, "Advance to nearest property", Property.class.getName())
                : new MoveToCard(CardType.COMMUNITY_CHEST, "Advance to Baltic Avenue", squares[3]);
        when(gameModel.steppedOnCards((Cards) squares[2], player)).thenReturn(card);

        assertMovementFinishes(squares[2], card.toString());
        assertEquals(3, player.getBoardPosition().get());
        verify(gameModel).steppedOnOwnable((Ownable) squares[3], player);
    }

    @Test
    void landingOnGoToJailDisablesRollingAfterMovement() throws Exception {
        player.advancePositionBy(30);

        // A one-step fixture keeps the real JavaFX animation short.
        assertMovementFinishes(new GoToJail(30, 29),
                "You have been send to jail! You stepped on Go To Jail square.\n"
                        + "To get out of jail you need to roll doubles.");

        assertTrue(player.isInJail().get());
        assertTrue(gameView.getRollButton().isDisabled());
    }

    private void assertMovementFinishes(Square square, String alertMessage) throws Exception {
        CountDownLatch animationFinished = new CountDownLatch(1);
        FutureTask<Void> startMovement = new FutureTask<>(() -> {
            gameView.getEndTurnButton().disableProperty().addListener((property, wasDisabled, isDisabled) -> {
                if (wasDisabled && !isDisabled) {
                    Platform.runLater(animationFinished::countDown);
                }
            });
            try (var alerts = mockConstruction(Alert.class, (alert, context) ->
                    assertEquals(alertMessage, context.arguments().get(1)))) {
                stepOnSquare(square);
                verify(alerts.constructed().get(0)).show();
            }
            return null;
        });
        Platform.runLater(startMovement);
        startMovement.get(10, TimeUnit.SECONDS);
        assertTrue(animationFinished.await(5, TimeUnit.SECONDS), "Movement animation did not finish");
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "12, 28"})
    void showsRentForAnotherPlayersSquare(int position, int rent) throws ReflectiveOperationException {
        Square square = gameModel.getBoard().getBoardSquares()[position];
        Ownable ownable = (Ownable) square;
        ownable.setOwner(new Player("Owner", "boot.png"));
        when(gameModel.steppedOnOwnable(ownable, player)).thenReturn(false);
        Die die = mock(Die.class);
        when(die.getDieRollTotal()).thenReturn(7);
        when(gameModel.getDie()).thenReturn(die);

        String expected = "You stepped on " + square.getName() + ", which is owned by Owner.\nPay rent $" + rent + ".";
        try (var alerts = mockConstruction(Alert.class,
                (alert, context) -> assertEquals(expected, context.arguments().get(1)))) {
            stepOnSquare(square);
            verify(alerts.constructed().get(0)).show();
        }
    }

    private void stepOnSquare(Square square) throws ReflectiveOperationException {
        var handler = GameController.class.getDeclaredMethod("stepOnSquare", Player.class, Square.class);
        handler.setAccessible(true);
        handler.invoke(controller, player, square);
    }

    // Stepping on a square dispatches the correct board square type to the model.
    @Test
    void squaresTriggerCorrectHandlers() throws ReflectiveOperationException {
        when(gameModel.steppedOnCards(any(Cards.class), any(Player.class))).thenReturn(new Card(CardType.COMMUNITY_CHEST, "test"));
        Square[] squares = gameModel.getBoard().getBoardSquares();

        try (var ignored = mockConstruction(Alert.class)) {
            stepOnSquare(squares[1]);
            stepOnSquare(squares[2]);
            stepOnSquare(squares[4]);
            stepOnSquare(squares[0]);
        }

        verify(gameModel).steppedOnOwnable(any(Ownable.class), any(Player.class));
        verify(gameModel).steppedOnCards(any(Cards.class), any(Player.class));
    }

    // Ending game returns the player to the main menu.
    @Test
    void returnsToMenuWhenGameEnded() throws ReflectiveOperationException {
        when(gameModel.hasGameEnded()).thenReturn(true);
        when(gameModel.getWinner()).thenReturn(player);
        MenuView menuView = mock(MenuView.class);
        Scene menuScene = mock(Scene.class);
        Scene gameScene = mock(Scene.class);
        Stage stage = mock(Stage.class);
        when(menuView.getScene()).thenReturn(menuScene);
        when(gameScene.getWindow()).thenReturn(stage);

        Field menuField = GameController.class.getDeclaredField("menuView");
        menuField.setAccessible(true);
        menuField.set(controller, menuView);

        try (var ignored = mockConstruction(Alert.class)) {
            controller.endTurnButtonPressed(gameScene);
        }

        verify(stage).setScene(menuScene);
        verify(stage).show();
    }
}
