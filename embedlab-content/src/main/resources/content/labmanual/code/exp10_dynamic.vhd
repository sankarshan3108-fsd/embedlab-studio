library IEEE;
use IEEE.STD_LOGIC_1164.ALL;
entity Traffic_FSM is
    Port ( clk        : in  STD_LOGIC;
           rst        : in  STD_LOGIC;
           car_sensor : in  STD_LOGIC;
           lights     : out STD_LOGIC_VECTOR(2 downto 0) ); -- R, Y, G
end Traffic_FSM;
architecture RTL of Traffic_FSM is
    type state_type is (S_RED, S_GREEN, S_YELLOW);
    signal current_state : state_type := S_RED;
begin
    process(clk, rst)
    begin
        if rst = '1' then
            current_state <= S_RED;
        elsif rising_edge(clk) then
            case current_state is
                when S_RED =>
                    if car_sensor = '1' then
                        current_state <= S_GREEN;
                    end if;
                when S_GREEN =>
                    current_state <= S_YELLOW;
                when S_YELLOW =>
                    current_state <= S_RED;
            end case;
        end if;
    end process;
    lights <= "100" when current_state = S_RED else
              "001" when current_state = S_GREEN else
              "010";
end RTL;
